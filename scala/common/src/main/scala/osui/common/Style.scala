package osui.common

/** Visual / behavioural modifiers that a widget may accept. */
final case class Style(
    enabled: Boolean = true,
    visible: Boolean = true,
    alignment: Alignment = Alignment.Start,
    tooltip: Option[String] = None,
    tag: Option[String] = None
)

/**
 * Where text/content sits inside a widget.
 *
 * Each case carries a stable integer code so the value can cross the JNI
 * boundary without every OS module having to map its own native enum values
 * (`NSTextAlignment`, Win32 `SS_*`, GTK `GtkAlignment`).
 */
enum Alignment(val jniValue: Int):
  case Start extends Alignment(0)
  case Center extends Alignment(1)
  case End extends Alignment(2)

object Alignment:
  /** Decode a JNI integer back into an [[Alignment]]; unknown codes -> [[Start]]. */
  def fromJni(code: Int): Alignment = code match
    case 1 => Center
    case 2 => End
    case _ => Start

/** Vertical placement of text inside a widget or row. */
enum VerticalAlignment(val jniValue: Int):
  case Top extends VerticalAlignment(0)
  case Center extends VerticalAlignment(1)
  case Bottom extends VerticalAlignment(2)

object VerticalAlignment:
  /** Decode a JNI integer; unknown codes use the centered default. */
  def fromJni(code: Int): VerticalAlignment = code match
    case 0 => Top
    case 2 => Bottom
    case _ => Center

/** Horizontal size policy for layout. */
enum SizePolicy:
  case Fixed, Expand, Shrink

/** Where a widget is anchored inside its parent container. */
final case class Anchor(top: Int, left: Int, bottom: Int, right: Int)

/** A widget may carry a unique id so events can be routed back to Scala. */
object WidgetIds:
  private val counter = new java.util.concurrent.atomic.AtomicLong(0L)
  def next(): Long = counter.incrementAndGet()