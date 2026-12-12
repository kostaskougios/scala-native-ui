package osui.common

/**
 * A rating / star control — a row of stars on macOS (built from star buttons,
 * since AppKit has no dedicated rating control), a rating control on Windows,
 * a rating box on Linux.
 *
 * A rating control displays `maxRating` stars and lets the user rate by
 * clicking one; the rating fires [[onRatingChanged]] carrying the new rating.
 * [[UiComponent.text]] reports the rating rendered as a string, and writing it
 * parses back and moves the rating. The rating is clamped to `0..maxRating`
 * (`0` means unrated), the behaviour every OS toolkit gives a rating control.
 *
 * As with every stateful widget here, a programmatic write ([[rating_=`]] /
 * [[UiComponent.text_=`]]) is silent: only a user-driven rating reports an
 * event, and re-rating the same value stays silent.
 */
trait UiRatingControl extends UiComponent:
  /** The number of stars the control displays; fixed at creation. */
  def maxRating: Int

  /** The current rating, always within `0..maxRating` (`0` = unrated). */
  def rating: Int
  def rating_=(r: Int): Unit

  /**
   * Register a listener fired when the user changes the rating, carrying the
   * new rating. Returns a de-registration token.
   */
  def onRatingChanged(listener: RatingChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offRatingChanged(sub: Subscription): Unit
