package osui.ui

import osui.common.Rectangle
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiFlow
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * A flow layout container — a `GtkFlowBox`-style surface on Linux, a manually
 * laid-out view on macOS, a flow panel on Windows.
 *
 * A flow lays its children out in rows: each child is placed after the previous
 * one, and a child that no longer fits the container's width starts a new row
 * beneath it. Every child keeps its own size — the flow only positions the
 * children, it never resizes them. [[spacing]] is the gap left between two
 * neighbours, on both axes.
 *
 * A flow carries no label of its own, so [[text]] is always the empty string
 * and writing it does nothing. It fires no events of its own — laying children
 * out is a layout action, not a user gesture the flow reports — and a
 * programmatic write ([[spacing_=`]]) is silent. Re-laying out happens whenever
 * a child is added or removed, the container is resized, or [[spacing_=`]]
 * changes.
 */
final class Flow private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiFlow with DisposableSupport:

  /** The flow's children, in creation order. */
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

  /** Adopt `child`: parent it into the flow and re-lay it out. */
  override def add(child: UiComponent): Unit = kids.synchronized:
    if !kids.contains(child) then
      bridge.nFlowAddChild(nativeHandle, child.nativeHandle)
      kids += child

  /** Detach `child` from the flow and re-lay out the remaining children. */
  override def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then
      bridge.nFlowRemoveChild(nativeHandle, child.nativeHandle)
      kids.remove(idx)

  // A flow carries no label of its own.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nFlowIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nFlowSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nFlowIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nFlowSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nFlowGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nFlowSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def spacing: Int = bridge.nFlowGetSpacing(nativeHandle)
  override def spacing_=(n: Int): Unit =
    bridge.nFlowSetSpacing(nativeHandle, n)

object Flow:
  /**
   * Create a flow inside `parent`, using the given frame.
   *
   * @param parent the container the flow is placed into — a window or another
   *               panel / group box
   */
  def create(parent: UiContainer, bounds: Rectangle = DefaultBounds): Flow =
    val bridge = Ui.nativeBridge
    val handle = bridge.nFlowCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Flow(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 160)