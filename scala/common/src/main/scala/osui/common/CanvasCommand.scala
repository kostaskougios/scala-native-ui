package osui.common

/**
 * One drawing command on a [[UiCanvas]] — the minimal algebra of shapes a
 * canvas can render: a stroked line, and a rectangle or oval that is either
 * stroked or filled. Coordinates are in the canvas's own coordinate space (the
 * toolkit's, so the origin convention belongs to the OS module — AppKit's is
 * the bottom-left), and each shape carries the [[Rgb]] colour it is drawn in.
 */
sealed trait CanvasCommand

object CanvasCommand:
  /** A straight line from `(x1, y1)` to `(x2, y2)`, stroked in `color`. */
  final case class Line(x1: Double, y1: Double, x2: Double, y2: Double, color: Rgb)
      extends CanvasCommand

  /**
   * A rectangle at `(x, y)` of the given size, stroked or filled in `color`.
   */
  final case class Rect(
      x: Double,
      y: Double,
      width: Double,
      height: Double,
      color: Rgb,
      filled: Boolean
  ) extends CanvasCommand

  /**
   * An oval inscribed in the rectangle at `(x, y)` of the given size, stroked
   * or filled in `color`.
   */
  final case class Oval(
      x: Double,
      y: Double,
      width: Double,
      height: Double,
      color: Rgb,
      filled: Boolean
  ) extends CanvasCommand
