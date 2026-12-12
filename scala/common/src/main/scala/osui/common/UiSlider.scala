package osui.common

/**
 * A slider — `NSSlider` on macOS, a trackbar on Windows, a `GtkScale` on
 * Linux.
 *
 * A slider presents a range of numeric values and lets the user pick one by
 * dragging a knob. Picking a value fires [[onValueChanged]] carrying both the
 * value it replaced and the new one. [[UiComponent.text]] reports the value
 * rendered as a string, and writing it parses back and moves the knob.
 *
 * The range is part of the control: [[minValue_=`]] and [[maxValue_=`]] widen
 * or narrow it, and [[value_=`]] clamps an out-of-range write to the range
 * rather than ignoring it (the behaviour every OS toolkit gives a slider).
 *
 * As with every stateful widget here, a programmatic write
 * ([[value_=`]] / [[UiComponent.text_=`]]) is silent: only a user-driven pick
 * reports an event.
 */
trait UiSlider extends UiComponent:
  /** The smallest value the slider presents. */
  def minValue: Double
  def minValue_=(v: Double): Unit

  /** The largest value the slider presents. */
  def maxValue: Double
  def maxValue_=(v: Double): Unit

  /** The currently selected value, always within [[minValue]]..[[maxValue]]. */
  def value: Double
  def value_=(v: Double): Unit

  /** Whether the slider runs top-to-bottom rather than left-to-right. */
  def isVertical: Boolean
  def setVertical(vertical: Boolean): Unit

  /**
   * How many tick marks the slider draws. `0` (the default) draws none; the
   * marks are visual guidance for the user and do not clamp [[value_=`]].
   */
  def numberOfTickMarks: Int
  def setNumberOfTickMarks(count: Int): Unit

  /**
   * Register a listener fired when the user changes the value, carrying both
   * the value it replaced and the new one. Returns a de-registration token.
   */
  def onValueChanged(listener: NumericChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offValueChanged(sub: Subscription): Unit
