package osui.ui

import osui.common.Rectangle
import osui.common.Rgb
import osui.common.SelectionChangeEvent
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiTabStrip
import osui.common.VerticalAlignment
import osui.common.WidgetIds
import osui.macos.ActionCallback
import osui.macos.JniBridge
import osui.macos.SelectionCallback
import osui.macos.SurfaceDragEndCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A tab strip — an `NSTabView` on macOS, a `SysTabControl32` on Windows, a
 * `GtkNotebook` on Linux.
 *
 * A tab strip shows exactly one tab at a time: [[tabs]] are the tab labels, and
 * the user picks a tab, which fires [[onSelectionChanged]]. There is no typed
 * value: [[text]] reports the selected tab's label (empty when there are no
 * tabs), and writing it selects the first matching tab.
 *
 * The native layer routes the pick through the tab view's real delegate and
 * echoes the same native handle; this class fans that single native callback out
 * to every registered listener.
 *
 * A tab strip always shows exactly one tab, so replacing the list with
 * [[setTabs]] selects the first tab (an empty list selects nothing), and it
 * cannot be deselected. As with every stateful widget here, a programmatic write
 * is silent: only a user-driven pick reports an event.
 */
final class TabStrip private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiTabStrip with DisposableSupport:

  /** Listeners registered against this tab strip, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, SelectionChangeEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)
  private val subCounter = new AtomicLong(0L)
  private var closableRef = false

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

  // A tab strip has no field value of its own: `text` is the selected tab's
  // label, and writing it is a programmatic selection of the first matching tab
  // (silent, like every other programmatic write; ignored when nothing matches).
  override def text: String = selectedTab.getOrElse("")
  override def text_=(s: String): Unit =
    val index = tabs.indexOf(s)
    if index >= 0 then selectedIndex = index

  override def isEnabled: Boolean = bridge.nTabStripIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nTabStripSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nTabStripIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nTabStripSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nTabStripGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nTabStripSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def tabs: Seq[String] = bridge.nTabStripGetTabs(nativeHandle).toSeq
  override def setTabs(tabs: Seq[String]): Unit =
    bridge.nTabStripSetTabs(nativeHandle, tabs.toArray)

  private var dragPayloadsRef = Seq.empty[String]
  override def setDragPayloads(payloads: Seq[String]): Unit =
    dragPayloadsRef = payloads
    bridge.nTabStripSetDragPayloads(nativeHandle, payloads.toArray)

  /** Register a handler for a tab drag ending outside an IDE window. */
  def onDragEndedOutside(listener: String => Unit): Unit =
    bridge.nSurfaceDragEndSetCallback(nativeHandle, new SurfaceDragEndCallback:
      override def onDragEnded(handle: Long, payload: String): Unit =
        if handle == nativeHandle then listener(payload)
    )

  private[osui] def dragPayloads: Seq[String] = dragPayloadsRef

  override def verticalAlignment: VerticalAlignment =
    VerticalAlignment.fromJni(bridge.nTabStripGetVerticalAlignment(nativeHandle))
  override def verticalAlignment_=(alignment: VerticalAlignment): Unit =
    bridge.nTabStripSetVerticalAlignment(nativeHandle, alignment.jniValue)

  override def selectedIndex: Int = bridge.nTabStripGetSelectedIndex(nativeHandle)
  override def selectedIndex_=(index: Int): Unit =
    bridge.nTabStripSetSelectedIndex(nativeHandle, index)

  override def selectedTab: Option[String] =
    val index = selectedIndex
    if index >= 0 then Some(tabs.apply(index)) else None

  /** Show a close icon on each tab. */
  def setClosable(closable: Boolean): Unit =
    closableRef = closable
    bridge.nTabStripSetClosable(nativeHandle, closable)

  /** Whether close icons are enabled for the tabs. */
  def isClosable: Boolean = closableRef

  /** The header's background and text colours. */
  def setPalette(background: Rgb, foreground: Rgb): Unit =
    bridge.nTabStripSetPalette(
      nativeHandle,
      Array(background.red, background.green, background.blue, background.alpha),
      Array(foreground.red, foreground.green, foreground.blue, foreground.alpha)
    )

  /** Read the header's background and text colours. */
  def palette: (Rgb, Rgb) =
    val values = Array.fill(8)(0.0)
    bridge.nTabStripGetPalette(nativeHandle, values)
    (
      Rgb(values(0), values(1), values(2), values(3)),
      Rgb(values(4), values(5), values(6), values(7))
    )

  /** Register the handler for a close-icon click. The clicked tab is selected
    * before the handler runs, so [[selectedIndex]] identifies it. */
  def onCloseRequested(listener: () => Unit): Unit =
    bridge.nSetActionCallback(nativeHandle, new ActionCallback:
      override def onClick(handle: Long): Unit =
        if handle == nativeHandle then listener()
    )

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
      if listeners.isEmpty then
        bridge.nTabStripSetSelectionChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new SelectionCallback:
      // The native layer reports only the new index; the routing key is this
      // widget, so events cannot cross between tab strips.
      override def onSelectionChanged(selectedIndex: Int): Unit =
        val evt = SelectionChangeEvent(componentId, selectedIndex)
        listeners.forEach((_, l) => l(evt))
    bridge.nTabStripSetSelectionChangedCallback(nativeHandle, callback)

object TabStrip:
  /**
   * Create a tab strip inside `parent`, using the given frame.
   *
   * @param tabs the strip's tab labels
   */
  def create(
      tabs: Seq[String],
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): TabStrip =
    val bridge = Ui.nativeBridge
    val handle = bridge.nTabStripCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val strip = new TabStrip(handle, bridge, WidgetIds.next())
    strip.setTabs(tabs)
    strip

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 240, 160)