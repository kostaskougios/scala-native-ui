package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Table
import osui.ui.Ui
import osui.ui.Window

/**
 * Table example — a grid of cities with a live status line, showing
 * selection-event handling, the table's text contract, and what replacing the
 * grid does to the selection.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.TableExample"
 * }}}
 *
 * A table shows the whole grid at once and scrolls when it outgrows the frame
 * (a horizontal scroller appears when the columns are wider than the frame).
 * Picking a row fires `onSelectionChanged`. A programmatic write
 * (`selectedIndex = ...` or `text = ...`) is silent, like every other widget's
 * programmatic write, so the status line is reconciled by hand. Replacing the
 * grid with `setRows` clears the selection; replacing only the headers keeps
 * it.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a table with column headers and a grid of rows.
 * 2. The selection event (`onSelectionChanged`) carrying the index of the
 *    newly selected row, used here for a live status line.
 * 3. Reading the current selection back (`selectedIndex` / `selectedRow`).
 * 4. Programmatic selection (`selectedIndex = ...`): silent, so the status
 *    line is reconciled by hand.
 * 5. Replacing the grid (`setRows`): the selection is cleared.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object TableExample:

  private val WindowWidth  = 620
  private val WindowHeight = 540

  def main(args: Array[String]): Unit =
    println("[TableExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Table Example", WindowWidth, WindowHeight)

      Label.create("Table example", window, Rectangle(40, 480, 480, 28))

      // --- the table itself ---------------------------------------------------
      Label.create("Cities of Greece:", window, Rectangle(40, 440, 300, 24))
      val cities = Table.create(
        Seq("City", "Population", "Area (km²)"),
        Seq(
          Seq("Athens", "3,706,991", "39"),
          Seq("Berlin", "3,644,826", "891"),
          Seq("Chios", "43,818", "1,003"),
          Seq("Delphi", "2,185", "105"),
          Seq("Rhodes", "53,086", "1,400"),
          Seq("Santorini", "15,550", "82")
        ),
        window,
        Rectangle(40, 250, 540, 180)
      )

      // --- status line fed by every selection ---------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 200, 540, 24))

      def describe(): Unit =
        val pick = cities.selectedRow.map(_.mkString(", ")).getOrElse("none")
        status.text = s"status: picked=$pick"

      // Sync the status line with the initial (empty) selection.
      describe()

      // Selection events: fired when the user picks a row from the grid.
      cities.onSelectionChanged: event =>
        println(
          s"[TableExample] selection -> row ${event.selectedIndex} " +
            cities.selectedRow.map(r => s"(${r.head})").getOrElse("")
        )
        describe()

      // --- programmatic selection: silent, so reconcile by hand ---------------
      val reset = Button.create("Reset to Athens", window, Rectangle(40, 140, 200, 40))
      reset.onAction: _ =>
        cities.selectedIndex = 0
        describe()
        println("[TableExample] programmatically reset selection to Athens")

      // --- replacing the grid: the selection is cleared ------------------------
      val refresh = Button.create("Refresh data", window, Rectangle(40, 80, 200, 40))
      refresh.onAction: _ =>
        cities.setRows(Seq(Seq("Athens", "3,706,991", "39")))
        describe()
        println("[TableExample] grid replaced — selection cleared")

      val quit = Button.create("Quit", window, Rectangle(460, 80, 120, 40))
      quit.onAction: _ =>
        println("[TableExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[TableExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[TableExample] window open — pick from the table, " +
          "or close the window to exit"
      )

    println("[TableExample] done")