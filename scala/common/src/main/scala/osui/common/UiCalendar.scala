package osui.common

/**
 * A calendar view — a composite month grid of day buttons on macOS (AppKit has
 * no calendar view, so the bridge builds one), a calendar on Windows, a
 * calendar on Linux.
 *
 * A calendar view shows one month at a time and lets the user pick a day by
 * clicking it; the pick fires [[onValueChanged]] carrying both the instant it
 * replaced and the new one, as epoch milliseconds. [[UiComponent.text]] reports
 * that instant rendered as a string, and writing it parses back and moves the
 * selection. The display can be moved a month at a time with
 * [[showPreviousMonth]] / [[showNextMonth]], which report nothing — only a day
 * pick does.
 *
 * As with every stateful widget here, a programmatic write
 * ([[dateValue_=`]] / [[UiComponent.text_=`]]) is silent: only a user-driven
 * pick reports an event.
 */
trait UiCalendar extends UiComponent:
  /**
   * The selected instant, as milliseconds since the Unix epoch. Writing a
   * value moves the selection — and the display, to the instant's month —
   * silently; the control holds whatever instant it is given.
   */
  def dateValue: Long
  def dateValue_=(millis: Long): Unit

  /**
   * The displayed month, as `(year, month)` with both 1-based (1 = January).
   * Moves with the selection and with [[showPreviousMonth]] /
   * [[showNextMonth]].
   */
  def displayedMonth: (Int, Int)

  /** Moves the display one month back; reports nothing. */
  def showPreviousMonth(): Unit

  /** Moves the display one month forward; reports nothing. */
  def showNextMonth(): Unit

  /**
   * Register a listener fired when the user picks a day, carrying both the
   * instant it replaced and the new one, as epoch milliseconds. Returns a
   * de-registration token.
   */
  def onValueChanged(listener: DateChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offValueChanged(sub: Subscription): Unit