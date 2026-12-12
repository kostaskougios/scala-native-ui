package osui.common

/**
 * A progress bar — `NSProgressIndicator` on macOS, a `msctls_progress32`
 * control on Windows, a `GtkProgressBar` on Linux.
 *
 * A progress bar reports how far a task has got. It is **determinate** (a
 * value within [[minValue]]..[[maxValue]]) or **indeterminate** (the task's
 * progress is unknown, so the bar shows motion instead). Setting
 * [[setIndeterminate]] starts the toolkit's indeterminate animation where one
 * exists.
 *
 * The bar fires no events of its own: it is the display half of a task, not a
 * control the user operates. [[UiComponent.text]] reports the value rendered
 * as a string, and writing it parses back and moves the bar.
 *
 * As with every stateful widget here, a programmatic write
 * ([[value_=`]] / [[UiComponent.text_=`]]) simply moves the bar; an
 * out-of-range value is clamped to the range rather than ignored.
 */
trait UiProgressBar extends UiComponent:
  /** The smallest value the bar represents. */
  def minValue: Double
  def minValue_=(v: Double): Unit

  /** The largest value the bar represents. */
  def maxValue: Double
  def maxValue_=(v: Double): Unit

  /**
   * The progress so far, always within [[minValue]]..[[maxValue]]. Meaningful
   * while the bar is determinate; the bar may still hold a value while it is
   * indeterminate.
   */
  def value: Double
  def value_=(v: Double): Unit

  /**
   * Whether the bar shows indeterminate progress (motion instead of a value).
   * A freshly created bar is determinate.
   */
  def isIndeterminate: Boolean
  def setIndeterminate(indeterminate: Boolean): Unit
