package osui.common

/**
 * A menu item that represents one member of a mutually exclusive selection — a
 * radio item.
 *
 * A radio item is created inside a [[UiMenuRadioGroup]] and is always On or Off:
 * selecting it clears the group's other members. A member cleared by the group's
 * exclusivity fires nothing of its own: only the item the user acted on reports
 * an event.
 */
trait UiRadioMenuItem extends UiMenuItem:
  /** Whether this item currently holds the group's selection. */
  def selected: Boolean
  def setSelected(selected: Boolean): Unit

  /**
   * Register a listener fired when the user selects this item, carrying the
   * state it moved from and to. Returns a de-registration token.
   */
  def onStateChanged(listener: ToggleEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offStateChanged(sub: Subscription): Unit
