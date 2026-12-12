package osui.ui

import osui.common.NumericChangeEvent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiSpinBox
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.ValueCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A spin box / numeric stepper — `NSStepper` on macOS, an `msctls_updown32`
 * control on Windows, a `GtkSpinButton` on Linux.
 *
 * A spin box presents a numeric range and lets the user step through it; each
 * step moves the value by [[increment]]. The step fires [[onValueChanged]]
 * carrying both the value it replaced and the new one; the native layer routes
 * the step through the control's real action path and this class fans that
 * single native callback out to every registered listener.
 *
 * There is no label of its own: [[text]] reports the value rendered as a
 * string, and writing it parses back and moves the value (text that is not a
 * number is ignored).
 */
final class SpinBox private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiSpinBox with DisposableSupport:

  /** Listeners registered against this spin box, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, NumericChangeEvent => Unit]()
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

  // A spin box has no label of its own: `text` is the value rendered as a
  // string, and writing it is a programmatic move of the value (silent, like
  // every other programmatic write; ignored when the text is not a number).
  override def text: String = value.toString
  override def text_=(s: String): Unit =
    val parsed =
      try
        Some(java.lang.Double.parseDouble(s.trim))
      catch
        case _: NumberFormatException => None
    parsed.foreach(v => value = v)

  override def isEnabled: Boolean = bridge.nSpinBoxIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nSpinBoxSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nSpinBoxIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nSpinBoxSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nSpinBoxGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nSpinBoxSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def minValue: Double = bridge.nSpinBoxGetMinValue(nativeHandle)
  override def minValue_=(v: Double): Unit =
    bridge.nSpinBoxSetMinValue(nativeHandle, v)

  override def maxValue: Double = bridge.nSpinBoxGetMaxValue(nativeHandle)
  override def maxValue_=(v: Double): Unit =
    bridge.nSpinBoxSetMaxValue(nativeHandle, v)

  override def increment: Double = bridge.nSpinBoxGetIncrement(nativeHandle)
  override def increment_=(v: Double): Unit =
    bridge.nSpinBoxSetIncrement(nativeHandle, v)

  override def value: Double = bridge.nSpinBoxGetValue(nativeHandle)
  override def value_=(v: Double): Unit =
    bridge.nSpinBoxSetValue(nativeHandle, v)

  /** Register a value-change listener; installs the native callback once. */
  override def onValueChanged(listener: NumericChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offValueChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nSpinBoxSetValueChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new ValueCallback:
      // The native layer reports both values; the routing key is this widget,
      // so events cannot cross between spin boxes.
      override def onValueChanged(oldValue: Double, newValue: Double): Unit =
        val evt = NumericChangeEvent(componentId, oldValue, newValue)
        listeners.forEach((_, l) => l(evt))
    bridge.nSpinBoxSetValueChangedCallback(nativeHandle, callback)

object SpinBox:
  /**
   * Create a spin box inside `parent`, using the given frame. The range and
   * step start at the toolkit default; set [[UiSpinBox.minValue_=`]] /
   * [[UiSpinBox.maxValue_=`]] / [[UiSpinBox.increment_=`]] to reshape them.
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): SpinBox =
    val bridge = Ui.nativeBridge
    val handle = bridge.nSpinBoxCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new SpinBox(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 24, 28)