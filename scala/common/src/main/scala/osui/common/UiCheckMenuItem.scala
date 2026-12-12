package osui.common

/**
 * A menu item that can be ticked — a check item.
 *
 * Unlike a plain [[UiMenuItem]], whose event is a one-off activation, a check
 * item reports the state it moved to, together with the state it moved from. As
 * with every stateful control, a programmatic write ([[checked_=`]]) is silent:
 * only a user-driven toggle reports an event.
 */
trait UiCheckMenuItem extends UiMenuItem:
  /** Whether the item is currently ticked. */
  def checked: Boolean
  def checked_=(checked: Boolean): Unit

  /** Convenience for the common "is it ticked?" question. */
  def isChecked: Boolean = checked

  /**
   * Register a listener fired whenever the item is toggled, carrying both the
   * state that preceded the change and the new one. Returns a de-registration
   * token.
   */
  def onStateChanged(listener: ToggleEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offStateChanged(sub: Subscription): Unit
