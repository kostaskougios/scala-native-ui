package osui.common

/**
 * Base type for every UI event. `componentId` identifies which Scala-level
 * widget the event came from.
 */
trait Event:
  def componentId: Long

/** Fired when the user activates a control (e.g. clicks a button). */
final case class ActionEvent(componentId: Long, actionName: String) extends Event

/** Fired when a control's text/value changes. */
final case class ValueChangeEvent(componentId: Long, oldValue: String, newValue: String)
    extends Event

/** Fired when selection changes in a list/combobox. */
final case class SelectionChangeEvent(componentId: Long, selectedIndex: Int) extends Event

/**
 * Fired when a numeric control (e.g. a slider) changes its value. Carries both
 * values because a listener usually needs the one it replaced to decide what
 * else to do, and re-reading the control would race a second concurrent change.
 */
final case class NumericChangeEvent(componentId: Long, oldValue: Double, newValue: Double)
    extends Event

/**
 * Fired when a date picker changes the date it holds. Carries both values, as
 * epoch milliseconds, because a listener usually needs the one it replaced to
 * decide what else to do, and re-reading the control would race a second
 * concurrent change.
 */
final case class DateChangeEvent(componentId: Long, oldValue: Long, newValue: Long) extends Event

/**
 * Fired when a colour well changes the colour it holds. Carries both colours
 * because a listener usually needs the one it replaced to decide what else to
 * do, and re-reading the control would race a second concurrent change.
 */
final case class ColorChangeEvent(componentId: Long, oldColor: Rgb, newColor: Rgb) extends Event

/**
 * Fired when a font chooser changes the font it holds. Carries both fonts
 * because a listener usually needs the one it replaced to decide what else to
 * do, and re-reading the control would race a second concurrent change.
 */
final case class FontChangeEvent(componentId: Long, oldFont: Font, newFont: Font) extends Event

/**
 * Fired when a file chooser picks a file. Carries the picked file's path,
 * because a listener needs to know which file was chosen.
 */
final case class FileChosenEvent(componentId: Long, path: String) extends Event

/**
 * Fired when a rating control changes the rating it holds. Carries the new
 * rating, because a listener needs to know what the rating moved to in order
 * to decide what else to do, and re-reading the control would race a second
 * concurrent change.
 */
final case class RatingChangeEvent(componentId: Long, rating: Int) extends Event

/** Fired when a control gains/loses keyboard focus. */
final case class FocusEvent(componentId: Long, focused: Boolean) extends Event

/** Listener registrations return a handle so they can be removed later. */
trait EventListener:
  def onEvent(event: Event): Unit

/** A token returned by `addXxxListener` allowing de-registration. */
final case class Subscription(handle: Long)

/**
 * Fired when a check box (or similar toggle) changes state.
 *
 * Carries both states because a listener usually needs to know what changed
 * in order to decide what else to do, and re-reading the control would race a
 * second concurrent change.
 */
final case class ToggleEvent(
    componentId: Long,
    oldState: CheckState,
    newState: CheckState
) extends Event

/**
 * Fired on each tick of a running timer. The tick fires on the timer's own
 * dispatch queue, not the UI thread — a periodic callback is time-driven.
 */
final case class TickEvent(componentId: Long) extends Event