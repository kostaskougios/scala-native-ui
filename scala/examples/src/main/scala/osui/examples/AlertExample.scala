package osui.examples

import osui.common.Rectangle
import osui.ui.Alert
import osui.ui.Button
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Alert example — a message box with a live status line, showing button-event
 * handling and the alert's message contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.AlertExample"
 * }}}
 *
 * An alert is a message box: a message, an optional informative sub-line and a
 * row of buttons, shown modally. Clicking "Show alert" runs the alert's modal
 * session (`exec`): it blocks until the user clicks one of the buttons, then
 * returns that button's index — the same index that arrives on `onButton`.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating an alert with a message, an informative sub-line and buttons.
 * 2. Running the alert modally (`exec`) and reading the clicked button's
 *    index back.
 * 3. The button event (`onButton`) carrying the clicked button's index, used
 *    here for a live status line.
 * 4. The alert's message / text contract.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object AlertExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[AlertExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Alert Example", WindowWidth, WindowHeight)

      Label.create("Alert example", window, Rectangle(40, 420, 480, 28))

      // --- the alert -----------------------------------------------------------
      // The buttons are fixed at creation: a message box's buttons are part of
      // the question it asks.
      val alert = Alert.create(
        "Save changes before quitting?",
        Seq("Save", "Discard", "Cancel"),
        informativeText = "Your changes will be lost if you don't save them."
      )

      // --- status line fed by every click ---------------------------------------
      val status = Label.create("status: no button clicked yet", window, Rectangle(40, 380, 480, 24))

      // Button events: fired when a button is clicked, carrying its index.
      alert.onButton: event =>
        val name = alert.buttons(event.buttonIndex)
        println(s"[AlertExample] clicked button ${event.buttonIndex} ($name)")
        status.text = s"status: clicked $name (index ${event.buttonIndex})"

      // --- controls --------------------------------------------------------------
      // Running the alert is modal: exec blocks until the user clicks one of
      // the buttons, then returns that button's index.
      val show = Button.create("Show alert", window, Rectangle(40, 330, 160, 40))
      show.onAction: _ =>
        println("[AlertExample] running the alert modally...")
        val index = alert.exec()
        println(s"[AlertExample] alert returned index $index")
        status.text = s"status: alert returned index $index (${alert.buttons(index)})"

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[AlertExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[AlertExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[AlertExample] window open — click \"Show alert\" to run the alert, " +
          "or close the window to exit"
      )

    println("[AlertExample] done")