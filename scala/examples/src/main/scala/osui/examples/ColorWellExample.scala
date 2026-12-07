package osui.examples

import osui.common.Rectangle
import osui.common.Rgb
import osui.ui.Button
import osui.ui.ColorWell
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Colour well example — a colour well with a live status line, showing
 * colour-change event handling and the well's text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.ColorWellExample"
 * }}}
 *
 * A colour well shows the colour it holds and lets the user change it. The
 * change fires `onColorChanged`, carrying both the colour it replaced and the
 * new one. A programmatic write (`color = ...`) is silent, like every other
 * widget's programmatic write, so the status line is reconciled by hand.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a colour well.
 * 2. The colour-change event (`onColorChanged`) carrying the replaced and the
 *    new colour, used here for a live status line.
 * 3. Reading the current colour back (`color` / `text`).
 * 4. Programmatic changes (`color = ...`): silent, so the status line is
 *    reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object ColorWellExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[ColorWellExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Colour Well Example", WindowWidth, WindowHeight)

      Label.create("Colour well example", window, Rectangle(40, 420, 480, 28))

      // --- the well -----------------------------------------------------------
      Label.create("Pick a colour:", window, Rectangle(40, 380, 240, 24))
      val well = ColorWell.create(window, Rectangle(40, 330, 40, 24))
      well.color = Rgb(0.25, 0.5, 0.75, 1.0)

      // --- status line fed by every change -------------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 280, 480, 24))

      def describe(): Unit =
        status.text = s"status: ${well.text}"

      // Sync the status line with the initial colour.
      describe()

      // Colour-change events: fired when the user changes the colour.
      well.onColorChanged: event =>
        println(
          s"[ColorWellExample] colour ${event.oldColor} -> ${event.newColor}"
        )
        describe()

      // --- programmatic changes: silent, so reconcile by hand -------------------
      val reset = Button.create("Reset to teal", window, Rectangle(40, 220, 180, 40))
      reset.onAction: _ =>
        well.color = Rgb(0.25, 0.5, 0.75, 1.0)
        describe()
        println("[ColorWellExample] programmatically reset the colour to teal")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[ColorWellExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[ColorWellExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[ColorWellExample] window open — pick a colour, " +
          "or close the window to exit"
      )

    println("[ColorWellExample] done")