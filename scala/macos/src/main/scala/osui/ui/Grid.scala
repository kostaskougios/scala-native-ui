package osui.ui

import osui.common.Rectangle
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiGrid
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * A grid layout container — a `GtkGrid`-style surface on Linux, a manually
 * laid-out view on macOS, a grid panel on Windows.
 *
 * A grid arranges its children in a fixed number of [[columns]], row by row:
 * the first [[columns]] children fill the first row, the next [[columns]] the
 * second, and so on. The cells are uniform — each is as large as the largest
 * child — and every child keeps its own size, placed at the top-left of its
 * cell; the grid only positions the children, it never resizes them.
 * [[spacing]] is the gap left between two cells, on both axes.
 *
 * A grid carries no label of its own, so [[text]] is always the empty string
 * and writing it does nothing. It fires no events of its own — laying children
 * out is a layout action, not a user gesture the grid reports — and a
 * programmatic write ([[columns_=`]] / [[spacing_=`]]) is silent. Re-laying out
 * happens whenever a child is added or removed, the container is resized, or
 * [[columns_=`]] / [[spacing_=`]] change.
 */
final class Grid private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiGrid with DisposableSupport:

  /** The grid's children, in creation order. */
  private val kids = ArrayBuffer.empty[UiComponent]

  // Disposal cascades down the tree: every child is disposed first, then the
  // container's own native object — releasing the parent first would leave
  // the children's views pointing at a released superview.
  override def dispose(): Unit =
    kids.synchronized(kids.foreach(_.dispose()))
    super.dispose()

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

  /** Adopt `child`: parent it into the grid and re-lay it out. */
  override def add(child: UiComponent): Unit = kids.synchronized:
    if !kids.contains(child) then
      bridge.nGridAddChild(nativeHandle, child.nativeHandle)
      kids += child

  /** Detach `child` from the grid and re-lay out the remaining children. */
  override def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then
      bridge.nGridRemoveChild(nativeHandle, child.nativeHandle)
      kids.remove(idx)

  // A grid carries no label of its own.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nGridIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nGridSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nGridIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nGridSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nGridGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nGridSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def columns: Int = bridge.nGridGetColumns(nativeHandle)
  override def columns_=(n: Int): Unit =
    bridge.nGridSetColumns(nativeHandle, n)

  override def spacing: Int = bridge.nGridGetSpacing(nativeHandle)
  override def spacing_=(n: Int): Unit =
    bridge.nGridSetSpacing(nativeHandle, n)

object Grid:
  /**
   * Create a grid inside `parent`, using the given frame.
   *
   * @param parent the container the grid is placed into — a window or another
   *               panel / group box
   */
  def create(parent: UiContainer, bounds: Rectangle = DefaultBounds): Grid =
    val bridge = Ui.nativeBridge
    val handle = bridge.nGridCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Grid(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 160)