package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.SpinBox
import osui.ui.Ui
import osui.ui.Window

/**
 * Spin box example — a numeric stepper with a live status line, showing
 * value-change event handling and the spin box's text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.SpinBoxExample"
 * }}}
 *
 * A spin box presents a numeric range and lets the user step through it; each
 * step moves the value by the increment. Stepping fires `onValueChanged`,
 * carrying both the value it replaced and the new one. A programmatic write
 * (`value = ...`) is silent, like every other widget's programmatic write, so
 * the status line is reconciled by hand.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a spin box with a range and increment.
 * 2. The value-change event (`onValueChanged`) carrying the replaced and the
 *    new value, used here for a live status line.
 * 3. Reading the current value back (`value` / `text`).
 * 4. Programmatic moves (`value = ...`): silent, so the status line is
 *    reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object SpinBoxExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[SpinBoxExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Spin Box Example", WindowWidth, WindowHeight)

      Label.create("Spin box example", window, Rectangle(40, 420, 480, 28))

      // --- the stepper: 0..10 in steps of 1 ------------------------------------
      Label.create("Cups of coffee:", window, Rectangle(40, 380, 240, 24))
      val cups = SpinBox.create(window, Rectangle(40, 340, 24, 28))
      cups.minValue = 0.0
      cups.maxValue = 10.0
      cups.increment = 1.0
      cups.value = 1.0

      // --- status line fed by every step ----------------------------------------
      val status = Label.create("status: 1 cup", window, Rectangle(40, 300, 480, 24))

      def describe(): Unit =
        val n = cups.value.toInt
        status.text = s"status: $n ${if n == 1 then "cup" else "cups"}"

      // Sync the status line with the initial value.
      describe()

      // Value-change events: fired when the user steps the value.
      cups.onValueChanged: event =>
        println(
          s"[SpinBoxExample] cups ${event.oldValue} -> ${event.newValue}"
        )
        describe()

      // --- programmatic moves: silent, so reconcile by hand ---------------------
      val reset = Button.create("Reset to 0", window, Rectangle(40, 240, 160, 40))
      reset.onAction: _ =>
        cups.value = 0.0
        describe()
        println("[SpinBoxExample] programmatically reset cups to 0")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[SpinBoxExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[SpinBoxExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[SpinBoxExample] window open — step the spinner, " +
          "or close the window to exit"
      )

    println("[SpinBoxExample] done")