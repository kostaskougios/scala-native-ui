package osui.ui

import osui.common.Rectangle
import osui.common.SelectionChangeEvent
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiSegmentedControl
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.SelectionCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A segmented control — `NSSegmentedControl` on macOS, a segmented button on
 * Windows, a `GtkStackSwitcher` / segmented box on Linux.
 *
 * A row of labelled segments of which the user picks exactly one; the pick
 * fires [[onSelectionChanged]]. There is no typed value: [[text]] reports the
 * selected segment (empty when nothing is selected), and writing it selects the
 * first matching segment.
 *
 * The native layer routes the pick through the control's real action target and
 * echoes the same native handle; this class fans that single native callback
 * out to every registered listener.
 */
final class SegmentedControl private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiSegmentedControl with DisposableSupport:

  /** Listeners registered against this control, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, SelectionChangeEvent => Unit]()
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

  // A segmented control has no field value of its own: `text` is the selected
  // segment, and writing it is a programmatic selection of the first matching
  // segment (silent, like every other programmatic write; ignored when nothing
  // matches).
  override def text: String = selectedSegment.getOrElse("")
  override def text_=(s: String): Unit =
    val index = segments.indexOf(s)
    if index >= 0 then selectedIndex = index

  override def isEnabled: Boolean = bridge.nSegmentedControlIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nSegmentedControlSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nSegmentedControlIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nSegmentedControlSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nSegmentedControlGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nSegmentedControlSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def segments: Seq[String] = bridge.nSegmentedControlGetSegments(nativeHandle).toSeq
  override def setSegments(segments: Seq[String]): Unit =
    bridge.nSegmentedControlSetSegments(nativeHandle, segments.toArray)

  override def selectedIndex: Int = bridge.nSegmentedControlGetSelectedIndex(nativeHandle)
  override def selectedIndex_=(index: Int): Unit =
    bridge.nSegmentedControlSetSelectedIndex(nativeHandle, index)

  override def selectedSegment: Option[String] =
    val index = selectedIndex
    if index >= 0 then Some(segments.apply(index)) else None

  /** Register a selection listener; installs the native callback once. */
  override def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offSelectionChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nSegmentedControlSetSelectionChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new SelectionCallback:
      // The native layer reports only the new index; the routing key is this
      // widget, so events cannot cross between segmented controls.
      override def onSelectionChanged(selectedIndex: Int): Unit =
        val evt = SelectionChangeEvent(componentId, selectedIndex)
        listeners.forEach((_, l) => l(evt))
    bridge.nSegmentedControlSetSelectionChangedCallback(nativeHandle, callback)

object SegmentedControl:
  /**
   * Create a segmented control inside `parent`, using the given frame.
   *
   * @param segments the control's segment labels
   */
  def create(
      segments: Seq[String],
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): SegmentedControl =
    val bridge = Ui.nativeBridge
    val handle = bridge.nSegmentedControlCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val control = new SegmentedControl(handle, bridge, WidgetIds.next())
    control.setSegments(segments)
    control

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 28)