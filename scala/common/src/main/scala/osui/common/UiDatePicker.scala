package osui.common

/**
 * A date picker / time picker — `NSDatePicker` on macOS, a `SysDateTimePick32`
 * control on Windows, a `GtkDatePicker` / `GtkScale` on Linux.
 *
 * A date picker lets the user pick a date (and, where the control shows one, a
 * time). Picking fires [[onValueChanged]] carrying both the instant it replaced
 * and the new one, as epoch milliseconds. [[UiComponent.text]] reports that
 * instant rendered as a string, and writing it parses back and moves the pick.
 *
 * The value is an **instant**, not a calendar field: epoch milliseconds are
 * unambiguous and round-trip exactly, whereas a wall-clock date would depend on
 * the picker's calendar and time zone.
 *
 * As with every stateful widget here, a programmatic write
 * ([[dateValue_=`]] / [[UiComponent.text_=`]]) is silent: only a user-driven
 * pick reports an event.
 */
trait UiDatePicker extends UiComponent:
  /**
   * The picked instant, as milliseconds since the Unix epoch. Writing a value
   * moves the pick; the control holds whatever instant it is given.
   */
  def dateValue: Long
  def dateValue_=(millis: Long): Unit

  /**
   * Register a listener fired when the user changes the picked instant,
   * carrying both the instant it replaced and the new one, as epoch
   * milliseconds. Returns a de-registration token.
   */
  def onValueChanged(listener: DateChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offValueChanged(sub: Subscription): Unit
