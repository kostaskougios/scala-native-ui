package osui.common

/**
 * A segmented control — `NSSegmentedControl` on macOS, a segmented button on
 * Windows, a `GtkStackSwitcher` / segmented box on Linux.
 *
 * A segmented control presents a row of labelled segments and lets the user
 * pick exactly one; the pick fires [[onSelectionChanged]]. There is no typed
 * value: [[UiComponent.text]] reports the selected segment (empty when none is
 * selected), and writing it selects the first matching segment.
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setSegments]] / [[UiComponent.text_=`]]) is
 * silent: only a user-driven pick reports an event. Replacing the segments
 * with [[setSegments]] clears the selection.
 */
trait UiSegmentedControl extends UiComponent:
  /** The control's segments, in order. */
  def segments: Seq[String]
  def setSegments(segments: Seq[String]): Unit

  /** The index of the currently selected segment, or -1 when none is selected. */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The currently selected segment, if any. */
  def selectedSegment: Option[String]

  /**
   * Register a listener fired when the user changes the selection, carrying
   * the index of the newly selected segment. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit
