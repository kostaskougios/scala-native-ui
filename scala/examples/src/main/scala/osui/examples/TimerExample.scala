package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Timer
import osui.ui.Ui
import osui.ui.Window

import java.util.concurrent.atomic.AtomicInteger

/**
 * Timer example — a headless periodic timer with start / stop buttons and a
 * live status line, showing tick-event handling.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.TimerExample"
 * }}}
 *
 * A timer is headless: no view, no geometry — it is a periodic callback.
 * While it runs it fires `onTick` every `intervalMs` milliseconds. The tick
 * fires on the timer's own dispatch queue, not the UI thread, so the tick
 * listener only prints (safe from any thread) and the status line is
 * reconciled by the start / stop buttons (which run on the UI thread).
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a headless timer with a fixed interval.
 * 2. The tick event (`onTick`) firing every interval while the timer runs.
 * 3. `start` / `stop` and the running state.
 * 4. Why the tick listener does not touch the UI directly (the tick fires on
 *    the timer's own queue), and how the status line is reconciled safely
 *    instead.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object TimerExample:

  private val WindowWidth  = 480
  private val WindowHeight = 360

  def main(args: Array[String]): Unit =
    println("[TimerExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Timer Example", WindowWidth, WindowHeight)

      Label.create("Timer example", window, Rectangle(40, 300, 400, 28))

      // --- the timer itself: headless, ticks every 500 ms ---------------------
      val timer = Timer.create(500)
      val ticks = new AtomicInteger(0)

      // Tick events: fired every 500 ms while the timer runs. The tick fires
      // on the timer's own dispatch queue, not the UI thread, so the listener
      // only prints — safe from any thread. (A listener that touched the UI
      // would have to hop to the UI thread itself.)
      timer.onTick: _ =>
        val n = ticks.incrementAndGet()
        println(s"[TimerExample] tick #$n (interval ${timer.intervalMs} ms)")

      // --- status line, reconciled by the buttons (UI thread) ------------------
      val status = Label.create("status: stopped", window, Rectangle(40, 250, 400, 24))

      // --- start / stop ---------------------------------------------------------
      val start = Button.create("Start", window, Rectangle(40, 180, 140, 40))
      start.onAction: _ =>
        timer.start()
        status.text = "status: running"
        println("[TimerExample] timer started")

      val stop = Button.create("Stop", window, Rectangle(200, 180, 140, 40))
      stop.onAction: _ =>
        timer.stop()
        // Reading the tick counter is safe from the UI thread, and the label
        // update runs on the UI thread (the button's action).
        status.text = s"status: stopped after ${ticks.get()} ticks"
        println(s"[TimerExample] timer stopped after ${ticks.get()} ticks")

      val quit = Button.create("Quit", window, Rectangle(340, 60, 100, 40))
      quit.onAction: _ =>
        println("[TimerExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        // Stop the timer before quitting: a running timer keeps ticking for
        // the lifetime of the process.
        timer.stop()
        println("[TimerExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[TimerExample] window open — start the timer, watch the ticks " +
          "arrive, or close the window to exit"
      )

    println("[TimerExample] done")