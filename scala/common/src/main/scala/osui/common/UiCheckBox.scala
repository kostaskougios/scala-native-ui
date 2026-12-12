package osui.common

/**
 * A check box — `NSButton` in switch/checkbox mode on macOS, `BS_AUTOCHECKBOX`
 * on Windows, `GtkCheckButton` on Linux.
 *
 * Unlike [[ActionComponent]] a check box reports a *state* rather than a
 * one-off activation, so the event carries the new state and the state that
 * preceded it.
 */
trait UiCheckBox extends UiComponent:
  /** The current state of the box. */
  def state: CheckState
  def state_=(s: CheckState): Unit

  /** Convenience for the common "is it ticked?" question. */
  def isChecked: Boolean = state != CheckState.Off

  /**
   * Whether this control can represent [[CheckState.Mixed]]. Set by the
   * implementation from what the underlying toolkit actually supports, so
   * callers can find out before relying on it.
   */
  def supportsMixedState: Boolean

  /**
   * Register a listener fired whenever the box is toggled, carrying both the
   * state that preceded the change and the new one. Returns a
   * de-registration token.
   */
  def onStateChanged(listener: ToggleEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offStateChanged(sub: Subscription): Unit
