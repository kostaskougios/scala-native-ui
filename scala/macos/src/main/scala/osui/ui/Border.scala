package osui.ui

import osui.common.BorderRegion
import osui.common.Rectangle
import osui.common.UiBorder
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable
import scala.collection.mutable.ArrayBuffer

/**
 * A border layout container — a manually laid-out view on macOS, a border panel
 * on Windows, a `GtkBox`-composed border on Linux.
 *
 * A border places its children into five named regions around the edges of the
 * container: [[BorderRegion.North]] (the top edge), [[BorderRegion.South]] (the
 * bottom edge), [[BorderRegion.East]] (the right edge), [[BorderRegion.West]]
 * (the left edge) and [[BorderRegion.Center]] (the middle). Each region holds
 * at most one child: adding a child to a region that already holds one removes
 * the child already there.
 *
 * The regions size themselves around the children they hold — north and south
 * span the full width at the child's own height, east and west take the child's
 * own width at the full height of the band left between north and south, and
 * centre fills whatever is left over. [[spacing]] is the gap left between two
 * adjacent regions, on both axes.
 *
 * Unlike the flow and grid containers — which only position their children and
 * never resize them — a border *sizes* its children to the region they occupy:
 * that is the point of a border layout. A child's own size (the bounds it was
 * given when it was added) is the size its region is built around.
 *
 * A border carries no label of its own, so [[text]] is always the empty string
 * and writing it does nothing. It fires no events of its own — laying children
 * out is a layout action, not a user gesture the border reports — and a
 * programmatic write ([[spacing_=`]]) is silent. Re-laying out happens whenever
 * a child is added or removed, the container is resized, or [[spacing_=`]]
 * changes.
 */
final class Border private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiBorder with DisposableSupport:

  /** The border's children, in creation order. */
  private val kids = ArrayBuffer.empty[UiComponent]

  // Disposal cascades down the tree: every child is disposed first, then the
  // container's own native object — releasing the parent first would leave
  // the children's views pointing at a released superview.
  override def dispose(): Unit =
    kids.synchronized(kids.foreach(_.dispose()))
    super.dispose()
  /** The region each child occupies. */
  private val regions = mutable.Map.empty[UiComponent, BorderRegion]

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
  override def children: Seq[UiComponent] = kids.synchronized(kids.toSeq)

  /**
   * Adopt `child` into `region`, replacing any child the region already holds.
   * Adopting a child that is already this border's child — in another region —
   * moves it.
   */
  override def add(child: UiComponent, region: BorderRegion): Unit = kids.synchronized:
    // A region holds at most one child: drop the one already there, unless it is
    // `child` itself (which would mean moving `child` within its own region).
    val occupant = regions.collectFirst:
      case (c, r) if r == region && c != child => c
    occupant.foreach(remove)
    bridge.nBorderAddChild(nativeHandle, child.nativeHandle, region.jniValue)
    if !regions.contains(child) then kids += child
    regions.update(child, region)

  /** Detach `child` from the border and re-lay out the remaining children. */
  override def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then
      bridge.nBorderRemoveChild(nativeHandle, child.nativeHandle)
      kids.remove(idx)
      regions.remove(child)

  /** The region `child` occupies, if `child` is this border's child. */
  override def regionOf(child: UiComponent): Option[BorderRegion] =
    kids.synchronized(regions.get(child))

  // A border carries no label of its own.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nBorderIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nBorderSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nBorderIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nBorderSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nBorderGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nBorderSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def spacing: Int = bridge.nBorderGetSpacing(nativeHandle)
  override def spacing_=(n: Int): Unit =
    bridge.nBorderSetSpacing(nativeHandle, n)

object Border:
  /**
   * Create a border inside `parent`, using the given frame.
   *
   * @param parent the container the border is placed into — a window or another
   *               panel / group box
   */
  def create(parent: UiContainer, bounds: Rectangle = DefaultBounds): Border =
    val bridge = Ui.nativeBridge
    val handle = bridge.nBorderCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Border(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 160)