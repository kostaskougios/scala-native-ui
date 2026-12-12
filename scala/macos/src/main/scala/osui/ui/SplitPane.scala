package osui.ui

import osui.common.Rectangle
import osui.common.SplitOrientation
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiSplitPane
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * A split pane — an `NSSplitView` on macOS, a splitter window on Windows, a
 * `GtkPaned` on Linux.
 *
 * A split pane is a container that divides its area into panes separated by a
 * divider the user can drag. Every child added to the split pane is a pane;
 * [[add]] adopts the pane natively however it was created, and adding or
 * removing a pane re-tiles the panes: they, plus the dividers between them,
 * fill the split pane again. [[dividerPosition]] is the position of the first
 * divider, from the leading edge: the left edge when
 * [[SplitOrientation.Horizontal]], the top edge when [[SplitOrientation.Vertical]];
 * it reads as `0` and writes are ignored when the split pane holds fewer than
 * two panes, and a position the panes cannot honour is clamped, exactly as
 * dragging the divider there would be.
 *
 * The orientation is fixed at creation. A split pane carries no label of its
 * own, so [[text]] is always the empty string and writing it does nothing. It
 * fires no events of its own — tiling the panes and dragging a divider are
 * layout actions, not gestures the container reports — and a programmatic
 * write ([[dividerPosition_=`]]) is silent.
 */
final class SplitPane private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long,
    private[osui] val splitOrientation: SplitOrientation
) extends UiSplitPane with DisposableSupport:

  /** The split pane's panes, in creation order. */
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

  /** Adopt `child` as a pane: parent it into the split pane and re-tile. */
  override def add(child: UiComponent): Unit = kids.synchronized:
    if !kids.contains(child) then
      bridge.nSplitPaneAddPane(nativeHandle, child.nativeHandle)
      kids += child

  /** Detach `child` from the split pane and re-tile the remaining panes. */
  override def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then
      bridge.nSplitPaneRemovePane(nativeHandle, child.nativeHandle)
      kids.remove(idx)

  // A split pane carries no label of its own.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nSplitPaneIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nSplitPaneSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nSplitPaneIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nSplitPaneSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nSplitPaneGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nSplitPaneSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  // The orientation is fixed at creation: the native layer applies it at create
  // time and there is no setter, so the Scala side remembers it.
  override def orientation: SplitOrientation = splitOrientation

  override def dividerPosition: Int = bridge.nSplitPaneGetDividerPosition(nativeHandle)
  override def dividerPosition_=(position: Int): Unit =
    bridge.nSplitPaneSetDividerPosition(nativeHandle, position)

object SplitPane:
  /**
   * Create a split pane inside `parent`, using the given frame.
   *
   * @param parent the container the split pane is placed into — a window or
   *               another panel / group box / split pane
   * @param orientation how the panes are arranged, fixed at creation
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds,
      orientation: SplitOrientation = SplitOrientation.Horizontal
  ): SplitPane =
    val bridge = Ui.nativeBridge
    val handle = bridge.nSplitPaneCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height,
      orientation.jniValue
    )
    new SplitPane(handle, bridge, WidgetIds.next(), orientation)

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 160)