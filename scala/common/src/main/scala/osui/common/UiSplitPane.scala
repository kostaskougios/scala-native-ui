package osui.common

/**
 * A split pane — an `NSSplitView` on macOS, a splitter window on Windows, a
 * `GtkPaned` on Linux.
 *
 * A split pane is a container that divides its area into panes separated by a
 * divider the user can drag. Every child added to the split pane is a pane;
 * panes are parented in the same way they are parented into a [[UiWindow]] or
 * a [[UiPanel]]. Adding or removing a pane re-tiles the panes: they, plus the
 * dividers between them, fill the split pane again.
 *
 * [[dividerPosition]] is the position of the split pane's first divider — the
 * distance in points from the leading edge: from the left edge when
 * [[SplitOrientation.Horizontal]], from the top edge when
 * [[SplitOrientation.Vertical]]. A split pane holding fewer than two panes has
 * no divider: the position reads as `0` and writing it is ignored. A position
 * the panes cannot honour is clamped, exactly as dragging the divider there
 * would be.
 *
 * The orientation is fixed at creation. Like the other containers here a split
 * pane fires no events of its own — tiling the panes and dragging a divider are
 * layout actions, not gestures the container reports — and a programmatic
 * write ([[dividerPosition_=`]]) is silent.
 */
trait UiSplitPane extends UiContainer:
  /** The way the split pane's panes are arranged; fixed at creation. */
  def orientation: SplitOrientation

  /**
   * The position of the split pane's first divider, from the leading edge: the
   * left edge when [[SplitOrientation.Horizontal]], the top edge when
   * [[SplitOrientation.Vertical]]. Reads as `0` when the split pane holds
   * fewer than two panes — there is no divider — and writing it is then
   * ignored.
   */
  def dividerPosition: Int
  def dividerPosition_=(position: Int): Unit
