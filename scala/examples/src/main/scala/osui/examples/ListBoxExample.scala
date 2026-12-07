package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.ListBox
import osui.ui.Ui
import osui.ui.Window

/**
 * List box example — a scrollable list of cities with a live status line,
 * showing selection-event handling and the list box's text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.ListBoxExample"
 * }}}
 *
 * A list box shows the whole list at once and scrolls when it outgrows the
 * frame. Picking an item fires `onSelectionChanged`. A programmatic write
 * (`selectedIndex = ...` or `text = ...`) is silent, like every other
 * widget's programmatic write, so the status line is reconciled by hand.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a list box with a list of items.
 * 2. The selection event (`onSelectionChanged`) carrying the index of the
 *    newly selected item, used here for a live status line.
 * 3. Reading the current selection back (`selectedIndex` / `selectedItem`).
 * 4. Programmatic selection (`selectedIndex = ...`): silent, so the status
 *    line is reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object ListBoxExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[ListBoxExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("List Box Example", WindowWidth, WindowHeight)

      Label.create("List box example", window, Rectangle(40, 420, 480, 28))

      // --- the list itself ---------------------------------------------------
      Label.create("Cities:", window, Rectangle(40, 380, 200, 24))
      val cities = ListBox.create(
        Seq("Athens", "Berlin", "Chios", "Delphi", "Ephesus", "Fira",
          "Rhodes", "Santorini", "Thessaloniki"),
        window,
        Rectangle(40, 200, 260, 160)
      )

      // --- status line fed by every selection ---------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 150, 480, 24))

      def describe(): Unit =
        val pick = cities.selectedItem.getOrElse("none")
        status.text = s"status: picked=$pick"

      // Sync the status line with the initial (empty) selection.
      describe()

      // Selection events: fired when the user picks an item from the list.
      cities.onSelectionChanged: event =>
        println(
          s"[ListBoxExample] selection -> index ${event.selectedIndex} " +
            cities.selectedItem.map(i => s"($i)").getOrElse("")
        )
        describe()

      // --- programmatic selection: silent, so reconcile by hand ---------------
      val reset = Button.create("Reset to Athens", window, Rectangle(40, 90, 200, 40))
      reset.onAction: _ =>
        cities.selectedIndex = 0
        describe()
        println("[ListBoxExample] programmatically reset selection to Athens")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[ListBoxExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[ListBoxExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[ListBoxExample] window open — pick from the list, " +
          "or close the window to exit"
      )

    println("[ListBoxExample] done")