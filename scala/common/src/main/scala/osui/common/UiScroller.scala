package osui.common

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
 * [[UiComponent.text]] is always the empty string, because a scroller carries
 * no label of its own.
 */
trait UiScroller extends UiContainer:
  /** The content the scroller scrolls, if it holds any. */
  def content: Option[UiComponent] = children.headOption
