package osui.common

/** A 2-D point in screen coordinates. */
final case class Point(x: Int, y: Int)

/** A rectangle described by an origin and a size. */
final case class Rectangle(x: Int, y: Int, width: Int, height: Int)
    extends Serializable

object Rectangle:
  def apply(width: Int, height: Int): Rectangle = Rectangle(0, 0, width, height)

/** A colour expressed as sRGB components in the 0.0–1.0 range. */
final case class Rgb(red: Double, green: Double, blue: Double, alpha: Double = 1.0)
    extends Serializable

object Rgb:
  val White: Rgb = Rgb(1.0, 1.0, 1.0)
  val Black: Rgb = Rgb(0.0, 0.0, 0.0)
  val Red: Rgb = Rgb(0.9, 0.1, 0.1)
  val Gray: Rgb = Rgb(0.5, 0.5, 0.5)

/**
 * A font: a family (typeface) and a point size. The size is a `Double` because
 * the native toolkits carry it as one (`NSFont.pointSize` is a `CGFloat`), even
 * though callers usually use whole numbers.
 */
final case class Font(family: String, size: Double) extends Serializable