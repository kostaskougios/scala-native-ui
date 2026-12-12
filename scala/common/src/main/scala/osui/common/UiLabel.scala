package osui.common

/**
 * A piece of non-interactive static text — `NSTextField` (label style) on
 * macOS, a `STATIC` control on Windows, `GtkLabel` on Linux.
 *
 * Labels carry no events of their own: they are the display half of a
 * controller/view pair and are updated from other widgets' event handlers.
 */
trait UiLabel extends UiComponent:
  /** Horizontal placement of the text inside the widget. */
  def alignment: Alignment
  def alignment_=(a: Alignment): Unit

  /**
   * Maximum number of display lines. `1` is a single clipped line; `0` means
   * unlimited, in which case the text wraps onto as many lines as it needs.
   */
  def maxLines: Int
  def maxLines_=(n: Int): Unit

  /** True when this label may occupy more than one line of text. */
  def isMultiline: Boolean = maxLines != 1
