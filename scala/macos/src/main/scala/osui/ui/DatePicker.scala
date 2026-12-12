package osui.ui

import osui.common.DateChangeEvent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiDatePicker
import osui.common.WidgetIds
import osui.macos.DateCallback
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A date picker / time picker — `NSDatePicker` on macOS, a `SysDateTimePick32`
 * control on Windows, a `GtkDatePicker` / `GtkScale` on Linux.
 *
 * A date picker lets the user pick a date (and, where the control shows one, a
 * time). The pick fires [[onValueChanged]] carrying both the instant it
 * replaced and the new one, as epoch milliseconds; the native layer routes the
 * pick through the control's real action path and this class fans that single
 * native callback out to every registered listener.
 *
 * The value is an instant, not a calendar field: [[dateValue]] is milliseconds
 * since the Unix epoch, which round-trip exactly. [[text]] reports that instant
 * rendered as a string, and writing it parses back and moves the pick.
 */
final class DatePicker private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiDatePicker with DisposableSupport:

  /** Listeners registered against this picker, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, DateChangeEvent => Unit]()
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

  // A date picker has no label of its own: `text` is the picked instant rendered
  // as a string, and writing it is a programmatic move of the pick (silent,
  // like every other programmatic write; ignored when the text is not a number).
  override def text: String = dateValue.toString
  override def text_=(s: String): Unit =
    val parsed =
      try
        Some(java.lang.Long.parseLong(s.trim))
      catch
        case _: NumberFormatException => None
    parsed.foreach(v => dateValue = v)

  override def isEnabled: Boolean = bridge.nDatePickerIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nDatePickerSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nDatePickerIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nDatePickerSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nDatePickerGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nDatePickerSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def dateValue: Long = bridge.nDatePickerGetValue(nativeHandle)
  override def dateValue_=(millis: Long): Unit =
    bridge.nDatePickerSetValue(nativeHandle, millis)

  /** Register a date-change listener; installs the native callback once. */
  override def onValueChanged(listener: DateChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offValueChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nDatePickerSetValueChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new DateCallback:
      // The native layer reports both instants; the routing key is this widget,
      // so events cannot cross between pickers.
      override def onValueChanged(oldValue: Long, newValue: Long): Unit =
        val evt = DateChangeEvent(componentId, oldValue, newValue)
        listeners.forEach((_, l) => l(evt))
    bridge.nDatePickerSetValueChangedCallback(nativeHandle, callback)

object DatePicker:
  /**
   * Create a date picker inside `parent`, using the given frame. The picker
   * holds whatever instant the control starts with; set [[UiDatePicker.dateValue_=`]]
   * to move it.
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): DatePicker =
    val bridge = Ui.nativeBridge
    val handle = bridge.nDatePickerCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new DatePicker(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 200, 40)