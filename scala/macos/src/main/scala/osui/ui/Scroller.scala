package osui.ui

import osui.common.Rectangle
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiScroller
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * A scrollable content container — an `NSScrollView` on macOS, a scrolled
 * panel on Windows, a `GtkScrolledWindow` on Linux.
 *
 * A scroller is a container whose content scrolls when it outgrows the visible
 * area. The content is adopted as the scroll view's document view: the scroll
 * view shows as much of the content as fits and provides scrollers for the
 * rest. A scroller holds at most one piece of content — adding a child to a
 * scroller that already holds one removes the child already there — and the
 * content keeps its own size, which is the size of the scrollable area.
 *
 * Like the other containers here a scroller fires no events of its own —
 * scrolling is a view action, not a user gesture the scroller reports — and
 * [[text]] is always the empty string, because a scroller carries no label of
 * its own.
 */
final class Scroller private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiScroller with DisposableSupport:

  /** The scroller's content, in creation order (at most one). */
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

  /**
   * Adopt `child` as the scroller's content, replacing any content it already
   * holds. A scroller holds at most one piece of content, so the child already
   * there (if any) is removed.
   */
  override def add(child: UiComponent): Unit = kids.synchronized:
    // Drop any content already held, unless it is `child` itself (which would
    // mean re-adding it).
    kids.filter(_ != child).foreach(remove)
    bridge.nScrollerAddChild(nativeHandle, child.nativeHandle)
    if !kids.contains(child) then kids += child

  /** Detach `child` from the scroller, if it is the content. */
  override def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then
      bridge.nScrollerRemoveChild(nativeHandle, child.nativeHandle)
      kids.remove(idx)

  // A scroller carries no label of its own.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nScrollerIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nScrollerSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nScrollerIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nScrollerSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nScrollerGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nScrollerSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

object Scroller:
  /**
   * Create a scroller inside `parent`, using the given frame.
   *
   * @param parent the container the scroller is placed into — a window or
   *               another container
   */
  def create(parent: UiContainer, bounds: Rectangle = DefaultBounds): Scroller =
    val bridge = Ui.nativeBridge
    val handle = bridge.nScrollerCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Scroller(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 160)