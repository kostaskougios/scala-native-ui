package osui.common

/**
 * A mutually exclusive selection of [[UiRadioMenuItem]]s.
 *
 * The group owns the exclusivity: selecting a member clears the others.
 * Programmatic changes ([[selectIndex]]) are silent, matching the other stateful
 * controls — only user-driven selection fires events.
 */
trait UiMenuRadioGroup:
  /** Stable identifier for this group, used to route native events. */
  def id: Long

  /** The group's members, in creation order. */
  def items: Seq[UiRadioMenuItem]

  /** The index of the selected member, or -1 when nothing is selected. */
  def selectedIndex: Int

  /**
   * Select the member at `index`, clearing the others. Silent: no events
   * fire, so a listener cannot observe its own programmatic write.
   */
  def selectIndex(index: Int): Unit

  /** The currently selected member, if any. */
  def selected: Option[UiRadioMenuItem]

  /**
   * Register a listener fired when the user changes the selection, carrying
   * the index of the newly selected member. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit
