package osui.common

/**
 * A control that produces an event when the user activates it.
 * Common to buttons, check boxes, menu items, etc.
 */
trait ActionComponent extends UiComponent:
  /** Register a listener fired on activation. Returns a de-registration token. */
  def onAction(listener: ActionEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offAction(sub: Subscription): Unit
