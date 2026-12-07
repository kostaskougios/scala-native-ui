package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.DatePicker
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Date picker example — a date picker with a live status line, showing
 * date-change event handling and the picker's text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.DatePickerExample"
 * }}}
 *
 * A date picker lets the user pick a date (and a time). Picking fires
 * `onValueChanged`, carrying both the instant it replaced and the new one, as
 * epoch milliseconds. A programmatic write (`dateValue = ...`) is silent, like
 * every other widget's programmatic write, so the status line is reconciled by
 * hand.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a date picker.
 * 2. The date-change event (`onValueChanged`) carrying the replaced and the new
 *    instant, used here for a live status line.
 * 3. Reading the current pick back (`dateValue` / `text`).
 * 4. Programmatic moves (`dateValue = ...`): silent, so the status line is
 *    reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object DatePickerExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  // A fixed instant to start from, so the example is deterministic.
  private val StartInstant = 1765123456000L

  def main(args: Array[String]): Unit =
    println("[DatePickerExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Date Picker Example", WindowWidth, WindowHeight)

      Label.create("Date picker example", window, Rectangle(40, 420, 480, 28))

      // --- the picker ---------------------------------------------------------
      Label.create("Pick a date:", window, Rectangle(40, 380, 240, 24))
      val picker = DatePicker.create(window, Rectangle(40, 320, 220, 40))
      picker.dateValue = StartInstant

      // --- status line fed by every pick ---------------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 270, 480, 24))

      def describe(): Unit =
        status.text = s"status: picked ${picker.dateValue}"

      // Sync the status line with the initial pick.
      describe()

      // Date-change events: fired when the user picks an instant.
      picker.onValueChanged: event =>
        println(
          s"[DatePickerExample] date ${event.oldValue} -> ${event.newValue}"
        )
        describe()

      // --- programmatic moves: silent, so reconcile by hand ---------------------
      val shift = Button.create("Shift +1 day", window, Rectangle(40, 210, 160, 40))
      shift.onAction: _ =>
        picker.dateValue = picker.dateValue + 86400000L
        describe()
        println("[DatePickerExample] programmatically shifted the pick by one day")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[DatePickerExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[DatePickerExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[DatePickerExample] window open — pick a date, " +
          "or close the window to exit"
      )

    println("[DatePickerExample] done")