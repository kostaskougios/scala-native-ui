package osui.common

/**
 * A single-line editable text input — `NSTextField` (editable style) on macOS,
 * an `EDIT` control on Windows, `GtkEntry` on Linux.
 *
 * Unlike [[UiLabel]] this control *is* interactive: it reports every text
 * change so Scala can react while the user types.
 */
trait UiTextField extends UiComponent:
  /**
   * Greyed-out hint shown by the widget while its text is empty.
   * The empty string means "no placeholder".
   */
  def placeholder: String
  def placeholder_=(s: String): Unit

  /**
   * Whether the text may be edited. A read-only field is still selectable,
   * which is how a "disabled but inspectable" input behaves on every OS.
   */
  def isEditable: Boolean
  def setEditable(editable: Boolean): Unit

  /**
   * Register a listener fired whenever the text changes, carrying both the
   * previous and the new value. Returns a de-registration token.
   */
  def onTextChanged(listener: ValueChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offTextChanged(sub: Subscription): Unit
