package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.ProgressBar
import osui.ui.Ui
import osui.ui.Window

/**
 * Progress bar example — a determinate bar driven by a button and an
 * indeterminate bar, showing the two flavours of the control.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.ProgressBarExample"
 * }}}
 *
 * A progress bar reports how far a task has got. It is display-only: it fires
 * no events. The determinate bar shows a value within its range; the
 * indeterminate bar shows motion instead of a value (setting it indeterminate
 * also starts the native animation).
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a determinate progress bar with a range and moving it.
 * 2. Creating an indeterminate progress bar (motion instead of a value).
 * 3. Reading the current value back (`value` / `text`).
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object ProgressBarExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[ProgressBarExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Progress Bar Example", WindowWidth, WindowHeight)

      Label.create("Progress bar example", window, Rectangle(40, 420, 480, 28))

      // --- the determinate bar: 0..100 ----------------------------------------
      Label.create("Loading:", window, Rectangle(40, 380, 200, 24))
      val loading = ProgressBar.create(window, Rectangle(40, 340, 400, 20))
      loading.minValue = 0.0
      loading.maxValue = 100.0
      loading.value = 0.0

      val status = Label.create("status: 0%", window, Rectangle(40, 300, 480, 24))

      // --- the indeterminate bar: motion instead of a value ---------------------
      Label.create("Working (indeterminate):", window, Rectangle(40, 260, 300, 24))
      val working = ProgressBar.create(window, Rectangle(40, 220, 400, 20))
      working.setIndeterminate(true)

      // --- buttons: advance the determinate bar ---------------------------------
      val step = Button.create("Step +10", window, Rectangle(40, 150, 160, 40))
      step.onAction: _ =>
        val next = math.min(loading.maxValue, loading.value + 10.0)
        loading.value = next
        status.text = s"status: ${next.toInt}%"
        println(s"[ProgressBarExample] determinate bar -> ${next.toInt}%")

      val reset = Button.create("Reset", window, Rectangle(220, 150, 160, 40))
      reset.onAction: _ =>
        loading.value = 0.0
        status.text = "status: 0%"
        println("[ProgressBarExample] determinate bar reset to 0%")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[ProgressBarExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[ProgressBarExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[ProgressBarExample] window open — step the determinate bar, " +
          "or close the window to exit"
      )

    println("[ProgressBarExample] done")