package osui.common

/** Visual / behavioural modifiers that a widget may accept. */
final case class Style(
    enabled: Boolean = true,
    visible: Boolean = true,
    alignment: Alignment = Alignment.Start,
    tooltip: Option[String] = None,
    tag: Option[String] = None
)

/** Where text/content sits inside a widget. */
enum Alignment:
  case Start, Center, End

/** Horizontal size policy for layout. */
enum SizePolicy:
  case Fixed, Expand, Shrink

/** Where a widget is anchored inside its parent container. */
final case class Anchor(top: Int, left: Int, bottom: Int, right: Int)

/** A widget may carry a unique id so events can be routed back to Scala. */
object WidgetIds {
  private val counter = new java.util.concurrent.atomic.AtomicLong(0L)
  def next(): Long = counter.incrementAndGet()
}