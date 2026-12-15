package osui.common

/**
 * A half-open character range `[start, end)` inside a text widget — the unit
 * a text area's selection and highlighting are expressed in. Counting is in
 * characters (the same unit [[UiTextArea.text]] is cut and pasted in), so a
 * range is valid wherever the text itself is.
 */
final case class TextRange(start: Int, end: Int)

/**
 * A multi-line editable text input — an `NSTextView` inside an
 * `NSScrollView` on macOS, a multiline `EDIT` control on Windows, a
 * `GtkTextView` on Linux.
 *
 * The long-form counterpart of [[UiTextField]]: the same text-change event,
 * but the content may span many lines and the widget scrolls when the text
 * outgrows its bounds.
 *
 * A text area is also a [[KeyComponent]]: it reports the keys pressed and
 * released while it has focus, which is what an editor built on it (key
 * bindings, autocomplete triggers) listens to.
 */
trait UiTextArea extends KeyComponent:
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

  /**
   * The current selection, as a half-open character range. A caret-only
   * selection (nothing selected) has `start == end`.
   */
  def selection: TextRange

  /**
   * Move the selection to the character range `[start, end)` and scroll it
   * into view. Out-of-range values are clamped to the document.
   */
  def setSelection(start: Int, end: Int): Unit

  /**
   * Insert `text` at the caret, replacing the selection when there is one —
   * the same edit a paste carries out. The insertion is reported through
   * [[onTextChanged]] like any other edit.
   */
  def insert(text: String): Unit

  /**
   * The rectangle the caret occupies, in screen coordinates — where a popup
   * (an autocomplete list, for instance) positions itself next to the caret.
   * A zero rectangle means the caret has no layout to report (the area has
   * no window, or the text has not been laid out yet).
   */
  def caretRect: Rectangle

  /**
   * Apply display attributes to the character range `[from, from + length)`:
   * the foreground colour is always applied, the background only when
   * `background` is `Some` with a positive alpha, and `bold` / `italic`
   * derive the matching font traits from the area's font. Out-of-range
   * values are clamped to the document.
   *
   * Highlighting is presentation only — it changes how the text is drawn,
   * never the text itself, and fires no event.
   */
  def highlightRange(
      from: Int,
      length: Int,
      foreground: Rgb,
      background: Option[Rgb],
      bold: Boolean,
      italic: Boolean
  ): Unit

  /**
   * Remove the highlighting from the character range `[from, from + length)`,
   * restoring the area's default drawing: the foreground, background and font
   * attributes a highlight left in the range are dropped. Out-of-range values
   * are clamped to the document.
   *
   * Presentation only, like [[highlightRange]] — it changes how the text is
   * drawn, never the text itself, and fires no event. It is how a caller
   * clears stale highlighting without forcing a colour of its own.
   */
  def clearHighlighting(from: Int, length: Int): Unit

  // --- surface palette -------------------------------------------------------
  // The area's own drawing colours, as opposed to a highlight's per-range
  // ones: the document background and the default text colour every
  // un-highlighted character is drawn in. A theme sets both so the area is
  // legible on the surface it sits on; [[clearHighlighting]] restores these
  // rather than the toolkit's fixed default.

  /**
   * The document background colour. Writing one makes the area draw its
   * background in that colour; before anything is written the area reports
   * the toolkit's current default resolved to sRGB components.
   */
  def backgroundColor: Rgb
  def backgroundColor_=(c: Rgb): Unit

  /**
   * The default foreground (text) colour: every character without a
   * highlight of its own is drawn in it, and text typed from now on takes
   * it. Writing one re-colours the whole document; before anything is
   * written the area reports the toolkit's current default (black when the
   * default drawing carries no colour of its own).
   */
  def foregroundColor: Rgb
  def foregroundColor_=(c: Rgb): Unit