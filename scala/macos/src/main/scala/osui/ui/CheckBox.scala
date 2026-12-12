package osui.ui

import osui.common.CheckState
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.ToggleEvent
import osui.common.UiCheckBox
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.ToggleCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A check box — `NSButton` in switch mode on macOS, `BS_AUTOCHECKBOX` on
 * Windows, `GtkCheckButton` on Linux.
 *
 * This is the first *stateful* widget in the bridge: unlike a [[Button]],
 * whose event is a one-off activation, a check box reports the state it moved
 * to, together with the state it moved from.
 *
 * The native layer installs one callback per box and echoes the box's native
 * handle; this class fans that single native callback out to every registered
 * listener.
 */
final class CheckBox private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiCheckBox with DisposableSupport:

  /** Listeners registered against this box, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, ToggleEvent => Unit]()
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

  override def text: String = bridge.nCheckBoxGetTitle(nativeHandle)
  override def text_=(s: String): Unit = bridge.nCheckBoxSetTitle(nativeHandle, s)

  override def isEnabled: Boolean = bridge.nCheckBoxIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nCheckBoxSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nCheckBoxIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nCheckBoxSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nCheckBoxGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nCheckBoxSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def state: CheckState =
    CheckState.fromJni(bridge.nCheckBoxGetState(nativeHandle))
  override def state_=(s: CheckState): Unit =
    bridge.nCheckBoxSetState(nativeHandle, s.jniValue)

  override def supportsMixedState: Boolean =
    bridge.nCheckBoxSupportsMixedState(nativeHandle)

  /** Register a toggle listener; installs the native callback once. */
  override def onStateChanged(listener: ToggleEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offStateChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nCheckBoxSetStateChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new ToggleCallback:
      // The native layer reports the two state codes; the routing key is
      // this widget, so events cannot cross between boxes.
      override def onStateChanged(oldState: Int, newState: Int): Unit =
        val evt = ToggleEvent(
          componentId,
          CheckState.fromJni(oldState),
          CheckState.fromJni(newState)
        )
        listeners.forEach((_, l) => l(evt))
    bridge.nCheckBoxSetStateChangedCallback(nativeHandle, callback)

object CheckBox:
  /**
   * Create a check box inside `parent`, using the given frame.
   *
   * @param title   the text shown beside the box
   * @param checked initial state; defaults to unticked
   */
  def create(
      title: String,
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds,
      checked: Boolean = false
  ): CheckBox =
    val bridge = Ui.nativeBridge
    val handle = bridge.nCheckBoxCreate(
      parent.nativeHandle, title, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val box = new CheckBox(handle, bridge, WidgetIds.next())
    if checked then box.state = CheckState.On
    box

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 24)