package osui.common

/**
 * A multi-line editable text input — an `NSTextView` inside an
 * `NSScrollView` on macOS, a multiline `EDIT` control on Windows, a
 * `GtkTextView` on Linux.
 *
 * The long-form counterpart of [[UiTextField]]: the same text-change event,
 * but the content may span many lines and the widget scrolls when the text
 * outgrows its bounds.
 */
trait UiTextArea extends UiComponent:
  /**
   * Whether the text may be edited. Like [[UiTextField]], a read-only area
   * keeps its content inspectable; the difference is that the content is
   * multi-line and scrollable rather than a single clipped line.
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
