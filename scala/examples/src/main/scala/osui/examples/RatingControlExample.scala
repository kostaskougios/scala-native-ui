package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.RatingControl
import osui.ui.Ui
import osui.ui.Window

/**
 * Rating / star control example — a product rating with a live status line,
 * showing rating-event handling and the rating control's text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.RatingControlExample"
 * }}}
 *
 * A rating control displays a row of stars of which the user lights any number
 * by clicking one. Rating fires `onRatingChanged` carrying the new rating. A
 * programmatic write (`rating = ...` or `text = ...`) is silent, like every
 * other widget's programmatic write, so the status line is reconciled by hand.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a rating control with a fixed number of stars.
 * 2. The rating event (`onRatingChanged`) carrying the new rating, used here
 *    for a live status line.
 * 3. Reading the current rating back (`rating`).
 * 4. Programmatic rating (`rating = ...`): silent, so the status line is
 *    reconciled by hand. An out-of-range rating is clamped into the range.
 * 5. A second, independent rating control: events do not cross between them.
 *
 * AppKit has no dedicated rating control, so this is built from a row of star
 * buttons; AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object RatingControlExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[RatingControlExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Rating Control Example", WindowWidth, WindowHeight)

      Label.create("Rating control example", window, Rectangle(40, 420, 480, 28))

      // --- the first rating control ------------------------------------------
      Label.create("Rate the product:", window, Rectangle(40, 380, 220, 24))
      val product = RatingControl.create(window, Rectangle(40, 340, 220, 28), maxRating = 5)

      // --- status line fed by every rating ------------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 290, 480, 24))

      def describe(): Unit =
        status.text = s"status: rated ${product.rating} of ${product.maxRating}"

      // Sync the status line with the initial (unrated) state.
      describe()

      // Rating events: fired when the user lights a star.
      product.onRatingChanged: event =>
        println(
          s"[RatingControlExample] rating -> ${event.rating} of ${product.maxRating}"
        )
        describe()

      // --- programmatic rating: silent, so reconcile by hand ------------------
      val reset = Button.create("Reset rating", window, Rectangle(40, 230, 200, 40))
      reset.onAction: _ =>
        product.rating = 0
        describe()
        println("[RatingControlExample] programmatically reset rating to 0")

      val preset = Button.create("Preset 4 stars", window, Rectangle(40, 170, 200, 40))
      preset.onAction: _ =>
        product.rating = 4
        describe()
        println("[RatingControlExample] programmatically preset rating to 4")

      // --- a second, independent rating control -------------------------------
      Label.create("Rate the service:", window, Rectangle(40, 120, 220, 24))
      val service = RatingControl.create(window, Rectangle(280, 110, 180, 28), maxRating = 3)
      service.onRatingChanged: event =>
        println(s"[RatingControlExample] service rating -> ${event.rating} of 3")

      val quit = Button.create("Quit", window, Rectangle(400, 40, 120, 40))
      quit.onAction: _ =>
        println("[RatingControlExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[RatingControlExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[RatingControlExample] window open — light up the stars, " +
          "or close the window to exit"
      )

    println("[RatingControlExample] done")