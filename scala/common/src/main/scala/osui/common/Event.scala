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
 * Fired when the user activates an item — a double-click on a tree node, say.
 * Carries the activated item's index, the same index the selection events
 * report; an activation is a distinct gesture from a pick, so it is its own
 * event (a double-click also selects the node, and both events fire).
 */
final case class ItemActivatedEvent(componentId: Long, index: Int) extends Event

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

/**
 * Fired when a key is pressed or released on a [[KeyComponent]].
 *
 * Carries the text the key produced (empty for keys that produce no text),
 * the platform hardware keycode, and the modifier keys held at the time — a
 * bitmask over [[KeyModifiers]] — which are the three facts a shortcut
 * listener needs. Press and release are separate listeners (see
 * [[KeyComponent.onKeyDown]] / [[KeyComponent.onKeyUp]]), so the event itself
 * carries no direction flag.
 */
final case class KeyEvent(
    componentId: Long,
    key: String,
    keyCode: Int,
    modifiers: Int
) extends Event

/**
 * The modifier keys a [[KeyEvent]] can report, as a bitmask.
 *
 * The bits are stable across platforms — each OS module maps its toolkit's
 * modifier flags onto them — so a shortcut check reads the same on every OS.
 * A key event may hold none, one or several; test one with
 * `(e.modifiers & KeyModifiers.Meta) != 0`.
 */
object KeyModifiers:
  /** Shift was held. */
  val Shift: Int = 1
  /** Control was held. */
  val Control: Int = 2
  /** Alt / Option was held. */
  val Alt: Int = 4
  /** Command (macOS) / Start (Windows) / Super (Linux) was held. */
  val Meta: Int = 8

/**
 * The mouse button a [[MouseEvent]] reports.
 *
 * Each case carries a stable integer code so the value can cross the JNI
 * boundary without every OS module having to map its own native constants. The
 * OS module derives the button from the event's kind (a press of the primary
 * button, the secondary button, or any further button), so it is correct for
 * both real and synthesised events.
 */
enum MouseButton(val jniValue: Int):
  /** The primary button — the left button on a conventional mouse. */
  case Left extends MouseButton(0)
  /** The secondary button — the right button, used for context menus. */
  case Right extends MouseButton(1)
  /** Any further button (the middle button, and so on). */
  case Other extends MouseButton(2)

object MouseButton:
  /** Decode a JNI integer back into a [[MouseButton]]; unknown codes -> [[Left]]. */
  def fromJni(code: Int): MouseButton = code match
    case 1 => Right
    case 2 => Other
    case _ => Left

/**
 * Fired when the pointer acts on a [[MouseComponent]] — a press, a release, a
 * move or a drag.
 *
 * Carries the location (`x`, `y`) in the component's own coordinate space — the
 * OS module converts the toolkit's window-relative location onto it, so the
 * point is where the pointer acted *on the widget* — the [[button]] the gesture
 * used, the [[clickCount]] (1 for a single click, 2 for a double, …) and the
 * modifier keys held at the time (a bitmask over [[KeyModifiers]]). Press,
 * release, move and drag are separate listeners (see [[MouseComponent]]), so
 * the event itself carries no gesture flag.
 *
 * A move carries no button or click of its own; those fields are still reported
 * (the button as the primary) so one event shape serves every gesture.
 */
final case class MouseEvent(
    componentId: Long,
    x: Double,
    y: Double,
    button: MouseButton,
    clickCount: Int,
    modifiers: Int
) extends Event

/**
 * Fired when something is dropped onto a [[MouseComponent]] that accepts
 * drag-and-drop.
 *
 * Carries the dropped payload as its text: a drop delivers the string on the
 * drag pasteboard, which is the payload a listener almost always wants. The
 * component decides what it accepts (by registering for drag types); a drop it
 * does not accept never reaches this listener.
 */
final case class DropEvent(componentId: Long, data: String) extends Event

/**
 * Fired when a dialog window is dismissed — closed, cancelled or otherwise
 * ended — carrying the result code the dismissal reported. A modal dialog's
 * [[osui.common.UiDialog.exec]] returns this same code, so a listener that
 * also drives the dialog can reconcile the two.
 */
final case class DialogEvent(componentId: Long, code: Int) extends Event

/**
 * Fired when a button in an alert / message box is clicked, carrying the
 * clicked button's index (0-based, in the order the buttons were added). The
 * alert's [[osui.common.UiAlert.exec]] returns this same index.
 */
final case class AlertEvent(componentId: Long, buttonIndex: Int) extends Event