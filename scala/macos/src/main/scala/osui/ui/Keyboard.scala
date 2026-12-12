package osui.ui

import osui.common.KeyEvent
import osui.common.KeyComponent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.KeyCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A keyboard component — a focusable view that reports key presses and
 * releases. On macOS it is an `NSControl` subclass whose `keyDown:` / `keyUp:`
 * overrides fire when the component has keyboard focus.
 *
 * Lives in the OS-neutral `osui.ui` package: application code refers to
 * `osui.ui.Keyboard` no matter which platform module it is compiled against.
 *
 * The object holds an opaque native `handle` plus a Scala-level `componentId`;
 * the native layer routes events by *handle* and this class fans a single
 * native callback out to every registered listener. A key has no text of its
 * own — it is a focus target, not a display — so [[text]] is always empty and
 * writing it is ignored.
 *
 * Press and release are separate listeners because a shortcut is usually
 * matched on the press. The native callback is installed once and detached when
 * the last listener of either kind is removed; a fresh registration reinstalls
 * it.
 */
final class Keyboard private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiComponent with KeyComponent with DisposableSupport:

  /** Key-down listeners keyed by subscription handle. */
  private val downListeners = new ConcurrentHashMap[Long, KeyEvent => Unit]()
  /** Key-up listeners keyed by subscription handle. */
  private val upListeners = new ConcurrentHashMap[Long, KeyEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)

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

  // A keyboard has no text of its own: it is a focus target, not a display.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nKeyboardIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nKeyboardSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nKeyboardIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nKeyboardSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nKeyboardGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nKeyboardSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  /**
   * Register a key-down listener. The native callback is installed once; it
   * dispatches to every registered listener for this keyboard.
   */
  override def onKeyDown(listener: KeyEvent => Unit): Subscription =
    val sub = Subscription(Keyboard.nextSubscription)
    downListeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a key-down listener and detach from native when none remain. */
  override def offKeyDown(sub: Subscription): Unit =
    if sub != null then
      downListeners.remove(sub.handle)
      detachIfEmpty()

  /**
   * Register a key-up listener. The native callback is installed once; it
   * dispatches to every registered listener for this keyboard.
   */
  override def onKeyUp(listener: KeyEvent => Unit): Subscription =
    val sub = Subscription(Keyboard.nextSubscription)
    upListeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a key-up listener and detach from native when none remain. */
  override def offKeyUp(sub: Subscription): Unit =
    if sub != null then
      upListeners.remove(sub.handle)
      detachIfEmpty()

  /** How many key-down listeners are currently attached. Primarily for tests. */
  def downListenerCount: Int = downListeners.size

  /** How many key-up listeners are currently attached. Primarily for tests. */
  def upListenerCount: Int = upListeners.size

  // Detach the native callback once no listener of either kind remains, so a
  // keyboard with no listeners reports nothing. A fresh registration reinstalls
  // it (the install marker resets).
  private def detachIfEmpty(): Unit =
    if downListeners.isEmpty && upListeners.isEmpty then
      bridge.nKeyboardSetKeyCallback(nativeHandle, null)
      installMarker.set(false)

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new KeyCallback:
      // The native layer reports the key on the AppKit main thread; the routing
      // key is this keyboard, so events cannot cross between keyboards.
      override def onKeyDown(handle: Long, key: String, keyCode: Int, modifiers: Int): Unit =
        if handle == nativeHandle then
          val evt = KeyEvent(componentId, key, keyCode, modifiers)
          downListeners.forEach((_, l) => l(evt))
      override def onKeyUp(handle: Long, key: String, keyCode: Int, modifiers: Int): Unit =
        if handle == nativeHandle then
          val evt = KeyEvent(componentId, key, keyCode, modifiers)
          upListeners.forEach((_, l) => l(evt))
    bridge.nKeyboardSetKeyCallback(nativeHandle, callback)

object Keyboard:
  private val subCounter = new AtomicLong(0L)
  private[osui] def nextSubscription: Long = subCounter.incrementAndGet()

  /** Create a keyboard component inside `parent`, using the given frame. */
  def create(parent: UiContainer, bounds: Rectangle = DefaultBounds): Keyboard =
    val bridge = Ui.nativeBridge
    val handle = bridge.nKeyboardCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Keyboard(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 200, 40)