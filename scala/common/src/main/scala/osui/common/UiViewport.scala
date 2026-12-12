package osui.common

/**
 * A scrollable viewport — a scroll surface that fills a window and scrolls the
 * content it holds.
 *
 * Like the [[UiToolbar]] and [[UiStatusBar]] a viewport is window-attached: it
 * belongs to a window rather than being parented into a view, so it carries no
 * geometry of its own — it is pinned to fill the window's content view and
 * stretches with it. Its content is what it scrolls: [[content]] reads the
 * component it scrolls, and writing it adopts a new one.
 *
 * A viewport holds at most one piece of content: writing [[content]] replaces
 * the component already there. The content keeps its own size, which is the
 * size of the scrollable area.
 *
 * A viewport differs from the [[UiScroller]] — a scrollable content container —
 * in that it is window-attached and fills the window, rather than being a
 * parented container with bounds of its own.
 *
 * AppKit has no dedicated per-window scroll surface, so on macOS the bridge
 * builds one from an `NSScrollView` attached to the window's content view.
 */
trait UiViewport extends UiDisposable:
  /** Stable identifier for this viewport. */
  def id: Long

  /** The content the viewport scrolls, if it holds any. */
  def content: Option[UiComponent]

  /**
   * Adopt `child` as the content the viewport scrolls, replacing any content it
   * already holds — a viewport holds at most one piece of content, so the
   * component already there (if any) is removed.
   */
  def content_=(child: UiComponent): Unit

  /** Whether the viewport is currently shown. */
  def isVisible: Boolean

  /** Show or hide the viewport. */
  def setVisible(visible: Boolean): Unit