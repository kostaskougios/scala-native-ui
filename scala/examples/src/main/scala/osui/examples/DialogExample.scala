package osui.examples

import osui.common.Point
import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Dialog
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Dialog example — a modeless dialog with a live status line, showing
 * dismiss-event handling and the dialog's title / text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.DialogExample"
 * }}}
 *
 * A dialog is a window the application fills and dismisses itself. This
 * example opens one modelessly: clicking "Open dialog" shows it without
 * blocking, and clicking "Dismiss" calls `dismiss(code)`, which fires
 * `onDismiss` carrying the code — the same code a modal `exec()` would
 * return. The dialog's `text` is its title.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a dialog and opening it modelessly (`open`).
 * 2. The dismiss event (`onDismiss`) carrying the dismissal code, used here
 *    for a live status line.
 * 3. Dismissing programmatically (`dismiss(code)`).
 * 4. The dialog's title / text contract.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object DialogExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[DialogExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Dialog Example", WindowWidth, WindowHeight)

      Label.create("Dialog example", window, Rectangle(40, 420, 480, 28))

      // --- the dialog ----------------------------------------------------------
      // A dialog is a top-level window, not a child of the example window: it
      // is placed on screen itself, and dismissed with a result code.
      val dialog = Dialog.create("Settings", 320, 200, at = Point(200, 220))

      // --- status line fed by every dismissal ----------------------------------
      val status = Label.create("status: dialog not open", window, Rectangle(40, 380, 480, 24))

      // Dismiss events: fired when the dialog is dismissed, carrying the code
      // the dismissal reported.
      dialog.onDismiss: event =>
        println(s"[DialogExample] dismissed with code ${event.code}")
        status.text = s"status: dismissed with code ${event.code}"

      // --- controls -------------------------------------------------------------
      // Opening shows the dialog modelessly: it appears and the caller keeps
      // going, staying exactly where it was placed.
      val open = Button.create("Open dialog", window, Rectangle(40, 330, 160, 40))
      open.onAction: _ =>
        dialog.open()
        println("[DialogExample] dialog opened modelessly")

      // Dismissing fires the dismiss event with the code the dismissal carries.
      val dismiss = Button.create("Dismiss (code 1)", window, Rectangle(40, 270, 180, 40))
      dismiss.onAction: _ =>
        dialog.dismiss(1)
        println("[DialogExample] dismissed the dialog with code 1")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[DialogExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[DialogExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[DialogExample] window open — open the dialog, then dismiss it, " +
          "or close the window to exit"
      )

    println("[DialogExample] done")