package osui.ui

import osui.common.UiComponent
import osui.common.UiViewport
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * A scrollable viewport — a scroll surface that fills a window and scrolls the
 * content it holds: an `NSScrollView` attached to the window's content view on
 * macOS.
 *
 * Like the [[Toolbar]] and [[StatusBar]] a viewport is window-attached: it
 * belongs to the window rather than being parented into a view, so it carries
 * no bounds of its own — it is pinned to fill the window's content view and
 * stretches with it. Its content is what it scrolls: [[content]] reads the
 * component it scrolls, and writing it adopts a new one.
 *
 * A viewport holds at most one piece of content: writing [[content]] replaces
 * the component already there. The content keeps its own size, which is the
 * size of the scrollable area. A viewport differs from the [[Scroller]] — a
 * scrollable content container — in that it is window-attached and fills the
 * window, rather than being a parented container with bounds of its own.
 */
final class Viewport private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiViewport with DisposableSupport:

  /** The viewport's content, in creation order (at most one). */
  private val kids = ArrayBuffer.empty[UiComponent]

  // Disposal cascades down the tree: the content is disposed first, then the
  // viewport's own native object — releasing the viewport first would leave
  // the content's view pointing at a released document view.
  override def dispose(): Unit =
    kids.synchronized(kids.foreach(_.dispose()))
    super.dispose()

  override def id: Long = componentId

  override def content: Option[UiComponent] = kids.synchronized(kids.headOption)

  /**
   * Adopt `child` as the content the viewport scrolls, replacing any content it
   * already holds. A viewport holds at most one piece of content, so the child
   * already there (if any) is removed.
   */
  override def content_=(child: UiComponent): Unit = kids.synchronized:
    kids.filter(_ != child).foreach(remove)
    bridge.nViewportSetContent(nativeHandle, child.nativeHandle)
    if !kids.contains(child) then kids += child

  /** Detach `child` from the viewport, if it is the content. */
  private def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then
      bridge.nViewportRemoveContent(nativeHandle, child.nativeHandle)
      kids.remove(idx)

  override def isVisible: Boolean = bridge.nViewportIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nViewportSetVisible(nativeHandle, visible)

object Viewport:
  /**
   * Create a viewport and attach it to `window`. The viewport is pinned to fill
   * the window's content view and stretches with it; it carries no bounds of
   * its own.
   */
  def create(window: Window): Viewport =
    val bridge = Ui.nativeBridge
    val handle = bridge.nViewportCreate(window.nativeHandle)
    new Viewport(handle, bridge, WidgetIds.next())