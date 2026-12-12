package osui.ui

import osui.common.CheckState
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.ToggleEvent
import osui.common.UiContextMenu
import osui.common.UiRadioButton
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.ToggleCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A radio button — `NSButton` in radio mode on macOS, `BS_AUTORADIOBUTTON`
 * on Windows, `GtkRadioButton` on Linux.
 *
 * A radio button is created inside a [[RadioButtonGroup]] and is always On
 * or Off: selecting it clears the group's other members (AppKit enforces the
 * exclusivity natively, even for a programmatic write). The native layer
 * installs one callback per button and echoes the button's native handle;
 * this class fans that single native callback out to every registered
 * listener.
 */
final class RadioButton private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiRadioButton with DisposableSupport:

  /** Listeners registered against this button, keyed by subscription handle. */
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

  override def text: String = bridge.nRadioButtonGetTitle(nativeHandle)
  override def text_=(s: String): Unit = bridge.nRadioButtonSetTitle(nativeHandle, s)

  override def isEnabled: Boolean = bridge.nRadioButtonIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nRadioButtonSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nRadioButtonIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nRadioButtonSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nRadioButtonGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nRadioButtonSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def isSelected: Boolean = bridge.nRadioButtonIsSelected(nativeHandle)
  override def setSelected(selected: Boolean): Unit =
    bridge.nRadioButtonSetSelected(nativeHandle, selected)

  /** Register a state-change listener; installs the native callback once. */
  override def onStateChanged(listener: ToggleEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offStateChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nRadioButtonSetStateChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new ToggleCallback:
      // The native layer reports the two state codes; the routing key is
      // this widget, so events cannot cross between buttons.
      override def onStateChanged(oldState: Int, newState: Int): Unit =
        val evt = ToggleEvent(
          componentId,
          CheckState.fromJni(oldState),
          CheckState.fromJni(newState)
        )
        listeners.forEach((_, l) => l(evt))
    bridge.nRadioButtonSetStateChangedCallback(nativeHandle, callback)

object RadioButton:
  /**
   * Create a radio button inside `group`, using the given frame.
   *
   * @param title    the text shown beside the circle
   * @param selected initial selection; defaults to unselected
   */
  def create(
      title: String,
      group: RadioButtonGroup,
      bounds: Rectangle = DefaultBounds,
      selected: Boolean = false
  ): RadioButton =
    val bridge = Ui.nativeBridge
    val handle = bridge.nRadioButtonCreate(
      group.nativeHandle, title, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val radio = new RadioButton(handle, bridge, WidgetIds.next())
    if selected then radio.setSelected(true)
    group.adopt(radio)
    radio

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 24)