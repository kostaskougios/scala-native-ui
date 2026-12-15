package osui.ui

import osui.common.KeyEvent
import osui.common.Rectangle
import osui.common.Rgb
import osui.common.Subscription
import osui.common.TextRange
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiTextArea
import osui.common.ValueChangeEvent
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.KeyCallback
import osui.macos.TextChangeCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A multi-line editable text input — an `NSTextView` inside an `NSScrollView`
 * on macOS, a multiline `EDIT` control on Windows, a `GtkTextView` on Linux.
 *
 * The long-form counterpart of [[TextField]]: it reports every text change,
 * carrying both the previous and the new value, so Scala can react while the
 * user types. The content wraps to the widget's width and scrolls when it
 * outgrows the frame.
 *
 * The area is also a key-event target — the native view reports the keys
 * pressed and released while it has focus — and carries the editing surface an
 * editor built on it needs: the selection, insertion at the caret, the caret's
 * screen rectangle and per-range display attributes (syntax highlighting).
 *
 * The native layer installs one observer per area and echoes the area's
 * native handle; this class fans that single native callback out to every
 * registered listener.
 */
final class TextArea private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiTextArea with DisposableSupport:

  /** Text-change listeners registered against this area, keyed by sub handle. */
  private val listeners = new ConcurrentHashMap[Long, ValueChangeEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)

  /** Key-down / key-up listeners, keyed by subscription handle. */
  private val downListeners = new ConcurrentHashMap[Long, KeyEvent => Unit]()
  private val upListeners = new ConcurrentHashMap[Long, KeyEvent => Unit]()
  private val keyInstallMarker = new AtomicBoolean(false)

  private val subCounter = new AtomicLong(0L)

  override def id: Long = componentId
  override def accessibilityLabel: String = bridge.nAccessibilityGetLabel(nativeHandle)
  override def accessibilityLabel_=(s: String): Unit = bridge.nAccessibilitySetLabel(nativeHandle, s)
  override def accessibilityRole: String = bridge.nAccessibilityGetRole(nativeHandle)
  override def accessibilityRole_=(s: String): Unit = bridge.nAccessibilitySetRole(nativeHandle, s)

  // --- context menu ---------------------------------------------------------
  // The right-click hook: the attached menu's stored reference plus the one JNI
  // call that installs it on the widget's view. Writing None detaches it.
  @volatile private var contextMenuRef: Option[UiContextMenu] = None
  override def contextMenu: Option[UiContextMenu] = contextMenuRef
  override def contextMenu_=(menu: Option[UiContextMenu]): Unit =
    contextMenuRef = menu
    bridge.nContextMenuAttach(nativeHandle, menu.map(_.nativeHandle).getOrElse(0L))

  override def text: String = bridge.nTextAreaGetText(nativeHandle)
  override def text_=(s: String): Unit = bridge.nTextAreaSetText(nativeHandle, s)

  override def isEnabled: Boolean = bridge.nTextAreaIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nTextAreaSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nTextAreaIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nTextAreaSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nTextAreaGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nTextAreaSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def isEditable: Boolean = bridge.nTextAreaIsEditable(nativeHandle)
  override def setEditable(editable: Boolean): Unit =
    bridge.nTextAreaSetEditable(nativeHandle, editable)

  /** Register a text-change listener; installs the native callback once. */
  override def onTextChanged(listener: ValueChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offTextChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nTextAreaSetTextChangeCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new TextChangeCallback:
      // The native layer only reports the two strings; the routing key is
      // this widget, so events cannot cross between areas.
      override def onTextChanged(oldValue: String, newValue: String): Unit =
        val evt = ValueChangeEvent(componentId, oldValue, newValue)
        listeners.forEach((_, l) => l(evt))
    bridge.nTextAreaSetTextChangeCallback(nativeHandle, callback)

  // --- selection, insertion, caret and highlighting -------------------------

  /** The current selection, as a half-open character range. */
  override def selection: TextRange =
    val buf = Array.fill(2)(0)
    bridge.nTextAreaGetSelection(nativeHandle, buf)
    TextRange(buf(0), buf(1))

  /** Move the selection to `[start, end)` and scroll it into view. */
  override def setSelection(start: Int, end: Int): Unit =
    bridge.nTextAreaSetSelection(nativeHandle, start, end)

  /** Insert `text` at the caret, replacing the selection when there is one. */
  override def insert(text: String): Unit =
    bridge.nTextAreaInsertText(nativeHandle, text)

  /** The caret's rectangle in screen coordinates (zero when it has no layout). */
  override def caretRect: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nTextAreaGetCaretRect(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))

  /**
   * Apply display attributes to `[from, from + length)`: the foreground is
   * always applied, the background only when `background` is `Some` with a
   * positive alpha, and `bold` / `italic` derive the matching font traits.
   */
  override def highlightRange(
      from: Int,
      length: Int,
      foreground: Rgb,
      background: Option[Rgb],
      bold: Boolean,
      italic: Boolean
  ): Unit =
    val fg = Array(
      foreground.red, foreground.green, foreground.blue, foreground.alpha
    )
    val bg = background match
      case Some(c) => Array(c.red, c.green, c.blue, c.alpha)
      case None    => Array.empty[Double]
    bridge.nTextAreaHighlightRange(nativeHandle, from, length, fg, bg, bold, italic)

  /**
   * Drop the highlighting from `[from, from + length)`, restoring the area's
   * default drawing.
   */
  override def clearHighlighting(from: Int, length: Int): Unit =
    bridge.nTextAreaClearHighlighting(nativeHandle, from, length)

  // --- surface palette ------------------------------------------------------
  // The area's own drawing colours: the document background and the default
  // text colour a theme sets so the area is legible on its surface.

  override def backgroundColor: Rgb =
    val buf = Array.fill(4)(0.0)
    bridge.nTextAreaGetBackground(nativeHandle, buf)
    Rgb(buf(0), buf(1), buf(2), buf(3))
  override def backgroundColor_=(c: Rgb): Unit =
    bridge.nTextAreaSetBackground(nativeHandle, c.red, c.green, c.blue, c.alpha)

  override def foregroundColor: Rgb =
    val buf = Array.fill(4)(0.0)
    bridge.nTextAreaGetForeground(nativeHandle, buf)
    Rgb(buf(0), buf(1), buf(2), buf(3))
  override def foregroundColor_=(c: Rgb): Unit =
    bridge.nTextAreaSetForeground(nativeHandle, c.red, c.green, c.blue, c.alpha)

  // --- key events -----------------------------------------------------------
  // The native view reports the keys pressed and released while it has focus;
  // one native callback carries both directions and is fanned out to the
  // press and release listeners below. Like the keyboard, the callback is
  // installed once and detached when the last listener of either kind is
  // removed; a fresh registration reinstalls it.

  /** Register a key-down listener; installs the native callback once. */
  override def onKeyDown(listener: KeyEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    downListeners.put(sub.handle, listener)
    ensureNativeKeyInstalled()
    sub

  /** Remove a key-down listener and detach from native when none remain. */
  override def offKeyDown(sub: Subscription): Unit =
    if sub != null then
      downListeners.remove(sub.handle)
      detachNativeKeyIfEmpty()

  /** Register a key-up listener; installs the native callback once. */
  override def onKeyUp(listener: KeyEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    upListeners.put(sub.handle, listener)
    ensureNativeKeyInstalled()
    sub

  /** Remove a key-up listener and detach from native when none remain. */
  override def offKeyUp(sub: Subscription): Unit =
    if sub != null then
      upListeners.remove(sub.handle)
      detachNativeKeyIfEmpty()

  /** How many key-down listeners are currently attached. Primarily for tests. */
  def downListenerCount: Int = downListeners.size

  /** How many key-up listeners are currently attached. Primarily for tests. */
  def upListenerCount: Int = upListeners.size

  private def detachNativeKeyIfEmpty(): Unit =
    if downListeners.isEmpty && upListeners.isEmpty then
      bridge.nTextAreaSetKeyCallback(nativeHandle, null)
      keyInstallMarker.set(false)

  private def ensureNativeKeyInstalled(): Unit =
    if keyInstallMarker.get() then return
    keyInstallMarker.set(true)
    val callback = new KeyCallback:
      // The native layer reports the key on the AppKit main thread; the routing
      // key is this widget, so events cannot cross between areas.
      override def onKeyDown(handle: Long, key: String, keyCode: Int, modifiers: Int): Unit =
        if handle == nativeHandle then
          val evt = KeyEvent(componentId, key, keyCode, modifiers)
          downListeners.forEach((_, l) => l(evt))
      override def onKeyUp(handle: Long, key: String, keyCode: Int, modifiers: Int): Unit =
        if handle == nativeHandle then
          val evt = KeyEvent(componentId, key, keyCode, modifiers)
          upListeners.forEach((_, l) => l(evt))
    bridge.nTextAreaSetKeyCallback(nativeHandle, callback)

object TextArea:
  /** Create a multi-line editable text area inside `parent`, using the given frame. */
  def create(
      text: String,
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): TextArea =
    val bridge = Ui.nativeBridge
    val handle = bridge.nTextAreaCreate(
      parent.nativeHandle, text, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new TextArea(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 320, 160)