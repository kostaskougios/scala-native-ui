package osui.common

/**
 * A component that reports keyboard focus gained and lost.
 *
 * Focus decides which component receives key events: a component gains focus
 * when it becomes the window's first responder and loses it when that changes.
 * Gain and loss are separate listeners because a component usually cares about
 * one of them (e.g. start an animation on gain, stop it on loss). Each
 * direction carries a [[FocusEvent]] whose `focused` flag records which
 * happened.
 */
trait FocusComponent extends UiComponent:
  /** Register a listener fired when the component gains focus. Returns a token. */
  def onFocusGained(listener: FocusEvent => Unit): Subscription

  /** Remove a previously registered focus-gained listener. */
  def offFocusGained(sub: Subscription): Unit

  /** Register a listener fired when the component loses focus. Returns a token. */
  def onFocusLost(listener: FocusEvent => Unit): Subscription

  /** Remove a previously registered focus-lost listener. */
  def offFocusLost(sub: Subscription): Unit
