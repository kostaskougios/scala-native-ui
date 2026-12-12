package osui.common

/**
 * A spin box / numeric stepper — `NSStepper` on macOS, an `msctls_updown32`
 * control on Windows, a `GtkSpinButton` on Linux.
 *
 * A spin box presents a numeric range and lets the user step through it: each
 * step moves the value by [[increment]] (wrapping at the ends where the
 * toolkit does so). Stepping fires [[onValueChanged]] carrying both the value
 * it replaced and the new one. [[UiComponent.text]] reports the value rendered
 * as a string, and writing it parses back and moves the value.
 *
 * The range and step are part of the control: [[minValue_=`]] /
 * [[maxValue_=`]] / [[increment_=`]] reshape it, and [[value_=`]] clamps an
 * out-of-range write to the range rather than ignoring it.
 *
 * As with every stateful widget here, a programmatic write
 * ([[value_=`]] / [[UiComponent.text_=`]]) is silent: only a user-driven step
 * reports an event.
 */
trait UiSpinBox extends UiComponent:
  /** The smallest value the spin box presents. */
  def minValue: Double
  def minValue_=(v: Double): Unit

  /** The largest value the spin box presents. */
  def maxValue: Double
  def maxValue_=(v: Double): Unit

  /** The step one user action moves the value by. */
  def increment: Double
  def increment_=(v: Double): Unit

  /** The current value, always within [[minValue]]..[[maxValue]]. */
  def value: Double
  def value_=(v: Double): Unit

  /**
   * Register a listener fired when the user steps the value, carrying both the
   * value it replaced and the new one. Returns a de-registration token.
   */
  def onValueChanged(listener: NumericChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offValueChanged(sub: Subscription): Unit
