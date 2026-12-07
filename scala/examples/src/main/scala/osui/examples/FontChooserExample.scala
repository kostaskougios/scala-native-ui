package osui.examples

import osui.common.Font
import osui.common.Rectangle
import osui.ui.Button
import osui.ui.FontChooser
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Font chooser example — a font chooser with a live status line, showing
 * font-change event handling and the chooser's text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.FontChooserExample"
 * }}}
 *
 * A font chooser holds a font (a family and a point size) and lets the user
 * change it. Changing it fires `onFontChanged`, carrying both the font it
 * replaced and the new one. A programmatic write (`font = ...`) is silent, like
 * every other widget's programmatic write, so the status line is reconciled by
 * hand. Clicking the chooser opens the system font panel.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a font chooser with an initial font.
 * 2. The font-change event (`onFontChanged`) carrying the replaced and the new
 *    font, used here for a live status line.
 * 3. Reading the current font back (`font` / `text`).
 * 4. Programmatic changes (`font = ...`): silent, so the status line is
 *    reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object FontChooserExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[FontChooserExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Font Chooser Example", WindowWidth, WindowHeight)

      Label.create("Font chooser example", window, Rectangle(40, 420, 480, 28))

      // --- the chooser ---------------------------------------------------------
      Label.create("Font:", window, Rectangle(40, 380, 240, 24))
      val chooser = FontChooser.create(window, Rectangle(40, 330, 220, 28))
      chooser.font = Font("Helvetica", 14.0)

      // --- status line fed by every change -------------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 280, 480, 24))

      def describe(): Unit =
        status.text = s"status: ${chooser.font.family} ${chooser.font.size}"

      // Sync the status line with the initial font.
      describe()

      // Font-change events: fired when the user changes the font.
      chooser.onFontChanged: event =>
        println(
          s"[FontChooserExample] font ${event.oldFont} -> ${event.newFont}"
        )
        describe()

      // --- programmatic changes: silent, so reconcile by hand -------------------
      val reset = Button.create("Reset font", window, Rectangle(40, 220, 180, 40))
      reset.onAction: _ =>
        chooser.font = Font("Helvetica", 14.0)
        describe()
        println("[FontChooserExample] programmatically reset the font")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[FontChooserExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[FontChooserExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[FontChooserExample] window open — click the chooser to pick a font, " +
          "or close the window to exit"
      )

    println("[FontChooserExample] done")