package osui.ui

import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiTextArea
import osui.common.ValueChangeEvent
import osui.common.WidgetIds
import osui.macos.JniBridge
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
 * The native layer installs one observer per area and echoes the area's
 * native handle; this class fans that single native callback out to every
 * registered listener.
 */
final class TextArea private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiTextArea with DisposableSupport:

  /** Listeners registered against this area, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, ValueChangeEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)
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