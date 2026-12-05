package osui.common

/**
 * Base type for every UI event. `componentId` identifies which Scala-level
 * widget the event came from.
 */
trait Event {
  def componentId: Long
}

/** Fired when the user activates a control (e.g. clicks a button). */
final case class ActionEvent(componentId: Long, actionName: String) extends Event

/** Fired when a control's text/value changes. */
final case class ValueChangeEvent(componentId: Long, oldValue: String, newValue: String)
    extends Event

/** Fired when selection changes in a list/combobox. */
final case class SelectionChangeEvent(componentId: Long, selectedIndex: Int) extends Event

/** Fired when a control gains/loses keyboard focus. */
final case class FocusEvent(componentId: Long, focused: Boolean) extends Event

/** Listener registrations return a handle so they can be removed later. */
trait EventListener {
  def onEvent(event: Event): Unit
}

/** A token returned by `addXxxListener` allowing de-registration. */
final case class Subscription(handle: Long)