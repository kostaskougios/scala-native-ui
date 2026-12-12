package osui.ui

import osui.common.CheckState
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.ToggleEvent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiSwitchButton
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.ToggleCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A toggle / switch button — `NSSwitch` on macOS, a toggle button on Windows,
 * a `GtkSwitch` on Linux.
 *
 * A switch button is a [[CheckBox]] in all but appearance: the same on/off
 * state and the same toggle event, rendered as a sliding switch rather than a
 * ticked box. The native layer installs one callback per switch and echoes the
 * switch's native handle; this class fans that single native callback out to
 * every registered listener.
 *
 * A bare switch carries no title, so [[text]] is always the empty string; and
 * it has no true mixed state, so [[supportsMixedState]] is false.
 */
final class SwitchButton private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiSwitchButton with DisposableSupport:

  /** Listeners registered against this switch, keyed by subscription handle. */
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

  // A bare switch carries no title: `text` is always the empty string, and
  // writing it does nothing.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nSwitchButtonIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nSwitchButtonSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nSwitchButtonIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nSwitchButtonSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nSwitchButtonGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nSwitchButtonSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def state: CheckState =
    CheckState.fromJni(bridge.nSwitchButtonGetState(nativeHandle))
  override def state_=(s: CheckState): Unit =
    bridge.nSwitchButtonSetState(nativeHandle, s.jniValue)

  // An NSSwitch has no true mixed state: the SDK keeps a Mixed write as-is,
  // but the bridge settles it as On — the ticked side.
  override def supportsMixedState: Boolean = false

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
      if listeners.isEmpty then bridge.nSwitchButtonSetStateChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new ToggleCallback:
      // The native layer reports the two state codes; the routing key is this
      // widget, so events cannot cross between switches.
      override def onStateChanged(oldState: Int, newState: Int): Unit =
        val evt = ToggleEvent(
          componentId,
          CheckState.fromJni(oldState),
          CheckState.fromJni(newState)
        )
        listeners.forEach((_, l) => l(evt))
    bridge.nSwitchButtonSetStateChangedCallback(nativeHandle, callback)

object SwitchButton:
  /**
   * Create a switch button inside `parent`, using the given frame.
   *
   * @param on initial state; defaults to off
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds,
      on: Boolean = false
  ): SwitchButton =
    val bridge = Ui.nativeBridge
    val handle = bridge.nSwitchButtonCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val sw = new SwitchButton(handle, bridge, WidgetIds.next())
    if on then sw.state = CheckState.On
    sw

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 40, 20)