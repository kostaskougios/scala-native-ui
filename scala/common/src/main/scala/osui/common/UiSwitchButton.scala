package osui.common

/**
 * A toggle / switch button — `NSSwitch` on macOS, a toggle button on Windows,
 * a `GtkSwitch` on Linux.
 *
 * A switch button is a [[UiCheckBox]] in all but appearance: the same on/off
 * state and the same toggle event, rendered as a sliding switch rather than a
 * ticked box. It carries no title of its own (a bare switch), so its
 * [[UiComponent.text]] is always the empty string, and it does not support the
 * mixed state.
 *
 * As with every stateful widget here, a programmatic write ([[state_=`]]) is
 * silent: only a user-driven toggle reports an event.
 */
trait UiSwitchButton extends UiCheckBox
