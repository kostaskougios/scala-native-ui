package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Slider
import osui.ui.Ui
import osui.ui.Window

/**
 * Slider example — a volume slider with tick marks and a live status line,
 * showing value-change event handling and the slider's text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.SliderExample"
 * }}}
 *
 * A slider presents a range of numeric values and lets the user pick one by
 * dragging a knob. Moving the knob fires `onValueChanged`, carrying both the
 * value it replaced and the new one. A programmatic write (`value = ...`) is
 * silent, like every other widget's programmatic write, so the status line is
 * reconciled by hand.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a slider with a range and tick marks.
 * 2. The value-change event (`onValueChanged`) carrying the replaced and the
 *    new value, used here for a live status line.
 * 3. Reading the current value back (`value` / `text`).
 * 4. Programmatic moves (`value = ...`): silent, so the status line is
 *    reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object SliderExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[SliderExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Slider Example", WindowWidth, WindowHeight)

      Label.create("Slider example", window, Rectangle(40, 420, 480, 28))

      // --- the volume slider: 0..100 with a tick every ten ---------------------
      Label.create("Volume:", window, Rectangle(40, 380, 200, 24))
      val volume = Slider.create(window, Rectangle(40, 330, 400, 24))
      volume.minValue = 0.0
      volume.maxValue = 100.0
      volume.setNumberOfTickMarks(11)
      volume.value = 50.0

      // --- a vertical brightness slider ----------------------------------------
      Label.create("Brightness:", window, Rectangle(40, 290, 200, 24))
      val brightness = Slider.create(window, Rectangle(460, 120, 24, 160))
      brightness.minValue = 0.0
      brightness.maxValue = 100.0
      brightness.setVertical(true)
      brightness.value = 80.0

      // --- status line fed by every change -------------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 80, 480, 24))

      def describe(): Unit =
        status.text =
          s"status: volume=${volume.value.toInt} brightness=${brightness.value.toInt}"

      // Sync the status line with the initial values.
      describe()

      // Value-change events: fired when the user moves a knob.
      volume.onValueChanged: event =>
        println(
          s"[SliderExample] volume ${event.oldValue} -> ${event.newValue}"
        )
        describe()
      brightness.onValueChanged: event =>
        println(
          s"[SliderExample] brightness ${event.oldValue} -> ${event.newValue}"
        )
        describe()

      // --- programmatic moves: silent, so reconcile by hand ---------------------
      val reset = Button.create("Reset volume to 0", window, Rectangle(40, 140, 200, 40))
      reset.onAction: _ =>
        volume.value = 0.0
        describe()
        println("[SliderExample] programmatically reset volume to 0")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[SliderExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[SliderExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[SliderExample] window open — drag the knobs, " +
          "or close the window to exit"
      )

    println("[SliderExample] done")