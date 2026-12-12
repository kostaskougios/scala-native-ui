package osui.common

/**
 * A custom drawing surface — a self-painting `NSControl` (an `NSView`
 * subclass) on macOS, a custom-painted control on Windows, a `GtkDrawingArea`
 * on Linux.
 *
 * A canvas renders a sequence of [[CanvasCommand]]s: the app supplies the
 * shapes (lines, rectangles and ovals, each with a colour), the toolkit paints
 * them, and [[commands]] reads the sequence back — the commands round-trip
 * exactly. Writing [[commands]] replaces the drawing and schedules a repaint.
 *
 * A canvas carries no events of its own (like [[UiLabel]]): it is a pure
 * display surface, and its interactive sibling is the [[UiImageView]]'s click.
 * It has no title: [[UiComponent.text]] is always empty and writing it is
 * ignored.
 */
trait UiCanvas extends UiComponent:
  /**
   * The drawing commands, in paint order. Writing replaces the sequence and
   * repaints; the commands round-trip exactly.
   */
  def commands: Seq[CanvasCommand]
  def commands_=(cmds: Seq[CanvasCommand]): Unit
