package osui.common

/**
 * A radio button — `NSButton` in radio mode on macOS, `BS_AUTORADIOBUTTON`
 * on Windows, `GtkRadioButton` on Linux.
 *
 * Unlike [[UiCheckBox]] a radio button is only meaningful inside a
 * [[UiRadioButtonGroup]]: its state is always On or Off (never Mixed), and
 * selecting it clears the group's other members.
 */
trait UiRadioButton extends UiComponent:
  /** Whether this button currently holds the group's selection. */
  def isSelected: Boolean
  def setSelected(selected: Boolean): Unit

  /**
   * Register a listener fired when the user selects this button, carrying the
   * state it moved from and to. Returns a de-registration token.
   *
   * A member cleared by the group's exclusivity fires nothing of its own:
   * only the button the user acted on reports an event.
   */
  def onStateChanged(listener: ToggleEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offStateChanged(sub: Subscription): Unit
