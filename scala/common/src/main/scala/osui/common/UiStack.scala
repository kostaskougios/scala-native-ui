package osui.common

/**
 * A stack / card layout — an `NSStackView` on macOS, a card panel on Windows,
 * a `GtkStack` on Linux.
 *
 * A stack is a container that shows exactly one of its children — a *card* — at
 * a time. Every child added to the stack is a card; [[selectedIndex]] picks
 * which one is shown, and the others are hidden. Cards are parented into the
 * stack the same way they are parented into a [[UiWindow]] or a [[UiPanel]].
 *
 * As with every stateful widget here, a programmatic write ([[selectedIndex_=`]])
 * is silent: the stack fires no events of its own — switching a card is a
 * layout action, not a user gesture the stack reports. An out-of-range index is
 * ignored, and a freshly created stack shows no card ([[selectedIndex]] is -1)
 * until one is selected.
 */
trait UiStack extends UiContainer:
  /**
   * The index of the card currently shown, or -1 when no card is shown. Writing
   * an out-of-range index is ignored.
   */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The card currently shown, if any. */
  def selected: Option[UiComponent] =
    val i = selectedIndex
    val cards = children
    if i >= 0 && i < cards.size then Some(cards(i)) else None
