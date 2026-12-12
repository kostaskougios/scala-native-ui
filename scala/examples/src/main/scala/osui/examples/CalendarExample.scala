package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Calendar
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Calendar example — a month grid with a live status line, showing day
 * selection, month navigation and the picker's text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.CalendarExample"
 * }}}
 *
 * A calendar view shows one month at a time; clicking a day picks it and
 * fires `onValueChanged`, carrying both the instant it replaced and the new
 * one, as epoch milliseconds. The ‹ › header buttons (and the
 * Previous / Next month buttons below) move the display a month at a time —
 * they report nothing, only a day pick does. A programmatic write
 * (`dateValue = ...`) is silent, like every other widget's programmatic
 * write, so the status line is reconciled by hand.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a calendar view.
 * 2. The date-change event (`onValueChanged`) carrying the replaced and the
 *    new instant, used here for a live status line.
 * 3. Reading the current pick back (`dateValue` / `text`).
 * 4. Programmatic moves (`dateValue = ...`): silent, so the status line is
 *    reconciled by hand.
 * 5. Month navigation (`showPreviousMonth` / `showNextMonth`), which moves
 *    the display without reporting anything.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object CalendarExample:

  private val WindowWidth  = 560
  private val WindowHeight = 560

  // A fixed instant to start from, so the example is deterministic.
  private val StartInstant = 1765123456000L

  def main(args: Array[String]): Unit =
    println("[CalendarExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Calendar Example", WindowWidth, WindowHeight)

      Label.create("Calendar example", window, Rectangle(40, 500, 480, 28))

      // --- the calendar -------------------------------------------------------
      Label.create("Pick a day:", window, Rectangle(40, 480, 240, 24))
      val calendar = Calendar.create(window, Rectangle(40, 230, 240, 240))
      calendar.dateValue = StartInstant

      // --- status line fed by every pick ---------------------------------------
      val status = Label.create("status: ready", window, Rectangle(320, 430, 200, 24))

      def describe(): Unit =
        status.text = s"status: picked ${calendar.dateValue}"

      // Sync the status line with the initial pick.
      describe()

      // Date-change events: fired when the user picks a day.
      calendar.onValueChanged: event =>
        println(
          s"[CalendarExample] date ${event.oldValue} -> ${event.newValue}"
        )
        describe()

      // --- month navigation: moves the display, reports nothing ----------------
      val next = Button.create("Next month", window, Rectangle(320, 370, 160, 40))
      next.onAction: _ =>
        calendar.showNextMonth()
        println(s"[CalendarExample] showing ${calendar.displayedMonth}")

      val prev = Button.create("Previous month", window, Rectangle(320, 310, 160, 40))
      prev.onAction: _ =>
        calendar.showPreviousMonth()
        println(s"[CalendarExample] showing ${calendar.displayedMonth}")

      // --- programmatic move: silent, so reconcile by hand ----------------------
      val shift = Button.create("Shift +1 day", window, Rectangle(320, 250, 160, 40))
      shift.onAction: _ =>
        calendar.dateValue = calendar.dateValue + 86400000L
        describe()
        println("[CalendarExample] programmatically shifted the pick by one day")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[CalendarExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[CalendarExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[CalendarExample] window open — pick a day, " +
          "or close the window to exit"
      )

    println("[CalendarExample] done")