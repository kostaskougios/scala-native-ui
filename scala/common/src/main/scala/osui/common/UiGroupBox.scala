package osui.common

/**
 * A group box — a [[UiPanel]] whose border carries a [[title]] — an `NSBox`
 * with a title on macOS, a `BS_GROUPBOX` control on Windows, a `GtkFrame` with
 * a label on Linux.
 *
 * A group box is a panel in all but appearance: the same children, the same
 * parenting, the same enabled/visibility/bounds. Its only addition is the
 * [[title]] drawn on its border, which labels the group.
 */
trait UiGroupBox extends UiPanel:
  /** The title drawn on the group box's border. */
  def title: String
  def title_=(s: String): Unit
