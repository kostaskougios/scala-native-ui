package osui.ui

import osui.common.NumericChangeEvent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiSlider
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.ValueCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A slider — `NSSlider` on macOS, a trackbar on Windows, a `GtkScale` on
 * Linux.
 *
 * A slider presents a range of numeric values and lets the user pick one by
 * dragging a knob. The pick fires [[onValueChanged]] carrying both the value
 * it replaced and the new one; the native layer routes the move through the
 * control's real action path and this class fans that single native callback
 * out to every registered listener.
 *
 * There is no label of its own: [[text]] reports the value rendered as a
 * string, and writing it parses back and moves the knob (text that is not a
 * number is ignored).
 */
final class Slider private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiSlider with DisposableSupport:

  /** Listeners registered against this slider, keyed by subscription handle. */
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

  // A slider has no label of its own: `text` is the value rendered as a
  // string, and writing it is a programmatic move of the knob (silent, like
  // every other programmatic write; ignored when the text is not a number).
  override def text: String = value.toString
  override def text_=(s: String): Unit =
    val parsed =
      try
        Some(java.lang.Double.parseDouble(s.trim))
      catch
        case _: NumberFormatException => None
    parsed.foreach(v => value = v)

  override def isEnabled: Boolean = bridge.nSliderIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nSliderSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nSliderIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nSliderSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nSliderGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nSliderSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def minValue: Double = bridge.nSliderGetMinValue(nativeHandle)
  override def minValue_=(v: Double): Unit =
    bridge.nSliderSetMinValue(nativeHandle, v)

  override def maxValue: Double = bridge.nSliderGetMaxValue(nativeHandle)
  override def maxValue_=(v: Double): Unit =
    bridge.nSliderSetMaxValue(nativeHandle, v)

  override def value: Double = bridge.nSliderGetValue(nativeHandle)
  override def value_=(v: Double): Unit =
    bridge.nSliderSetValue(nativeHandle, v)

  override def isVertical: Boolean = bridge.nSliderIsVertical(nativeHandle)
  override def setVertical(vertical: Boolean): Unit =
    bridge.nSliderSetVertical(nativeHandle, vertical)

  override def numberOfTickMarks: Int = bridge.nSliderGetNumberOfTickMarks(nativeHandle)
  override def setNumberOfTickMarks(count: Int): Unit =
    bridge.nSliderSetNumberOfTickMarks(nativeHandle, count)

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
      if listeners.isEmpty then bridge.nSliderSetValueChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new ValueCallback:
      // The native layer reports both values; the routing key is this widget,
      // so events cannot cross between sliders.
      override def onValueChanged(oldValue: Double, newValue: Double): Unit =
        val evt = NumericChangeEvent(componentId, oldValue, newValue)
        listeners.forEach((_, l) => l(evt))
    bridge.nSliderSetValueChangedCallback(nativeHandle, callback)

object Slider:
  /**
   * Create a slider inside `parent`, using the given frame. The range starts
   * at the toolkit default (0..1 on macOS); set [[UiSlider.minValue_=`]] /
   * [[UiSlider.maxValue_=`]] before [[UiSlider.value_=`]] to widen it.
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): Slider =
    val bridge = Ui.nativeBridge
    val handle = bridge.nSliderCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Slider(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 24)