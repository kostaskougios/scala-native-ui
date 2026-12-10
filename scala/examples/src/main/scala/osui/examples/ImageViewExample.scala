package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.ImageView
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

import java.io.ByteArrayOutputStream

/**
 * Image / icon view example — a clickable icon with a live status line, showing
 * action-event handling and the image view's distinctive behaviour: it shows an
 * image (whose bytes round-trip exactly) and reports a click on it, because a
 * plain NSImageView ignores the mouse — the native layer subclasses it so a
 * click reaches the app.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.ImageViewExample"
 * }}}
 *
 * The image is encoded in memory (java.awt + javax.imageio — pure encoding, no
 * display toolkit is touched), which keeps the example self-contained. Clicking
 * the icon fires `onAction` and the status line is updated; replacing the image
 * (`image = ...`) is silent, like every other widget's programmatic write.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating an image view from image bytes (the encoded image data, e.g. PNG).
 * 2. The click event (`onAction`) carrying the component id, used here for a
 *    live status line.
 * 3. Replacing the displayed image programmatically (`image = ...`): silent, so
 *    the status line is reconciled by hand.
 * 4. The empty text contract: an image view has no title.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object ImageViewExample:

  private val WindowWidth  = 420
  private val WindowHeight = 420

  /**
   * Encode a solid-colour square as an in-memory PNG. Pure encoding — no
   * display toolkit is touched — so the example needs no external resources.
   */
  private def makePng(rgb: Int): Array[Byte] =
    val img = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_RGB)
    var y = 0
    while y < 64 do
      var x = 0
      while x < 64 do
        img.setRGB(x, y, rgb)
        x += 1
      y += 1
    val out = new ByteArrayOutputStream()
    javax.imageio.ImageIO.write(img, "png", out)
    out.toByteArray

  private val IconA = makePng(0x3366CC)
  private val IconB = makePng(0xCC6633)

  def main(args: Array[String]): Unit =
    println("[ImageViewExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Image View Example", WindowWidth, WindowHeight)

      Label.create("Image / icon view example", window, Rectangle(40, 360, 340, 28))

      // --- the image view itself -----------------------------------------------
      // The icon starts as a blue square; its bytes round-trip exactly, so the
      // app always sees back the data it set.
      val icon = ImageView.create(IconA, window, Rectangle(40, 240, 64, 64))

      // --- status line fed by every click ---------------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 200, 340, 24))

      def describe(): Unit =
        status.text = s"status: icon clicked (id=${icon.id})"

      // Sync the status line with the initial state.
      describe()

      // Click events: fired when the user clicks the icon.
      icon.onAction: event =>
        println(s"[ImageViewExample] click -> component ${event.componentId}")
        describe()

      // --- replacing the image: silent, so reconcile by hand --------------------
      val swap = Button.create("Swap to orange", window, Rectangle(40, 140, 200, 40))
      swap.onAction: _ =>
        icon.image = IconB
        println("[ImageViewExample] swapped the icon to orange (silent write)")

      val quit = Button.create("Quit", window, Rectangle(260, 80, 120, 40))
      quit.onAction: _ =>
        println("[ImageViewExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[ImageViewExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[ImageViewExample] window open — click the icon, " +
          "or close the window to exit"
      )

    println("[ImageViewExample] done")