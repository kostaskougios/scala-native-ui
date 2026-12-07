package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.ComboBox
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Combo box example — a read-only drop-down and an editable combo box in one
 * window, showing selection-event handling and the editable / non-editable
 * flavours of the control.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.ComboBoxExample"
 * }}}
 *
 * A combo box shows one item at a time and reveals the rest in a drop-down.
 * Choosing an item fires `onSelectionChanged`. A programmatic write
 * (`selectedIndex = ...`) is silent, like every other widget's programmatic
 * write, so the status line is reconciled by hand.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a read-only drop-down and an editable combo box.
 * 2. The selection event (`onSelectionChanged`) carrying the index of the
 *    newly selected item, used here for a live status line.
 * 3. Reading the current selection back (`selectedIndex` / `selectedItem`).
 * 4. Programmatic selection (`selectedIndex = ...`): silent, so the status
 *    line is reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object ComboBoxExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[ComboBoxExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Combo Box Example", WindowWidth, WindowHeight)

      Label.create("Combo box example", window, Rectangle(40, 420, 480, 28))

      // --- read-only drop-down: pick a fruit ---------------------------------
      Label.create("Fruit (read-only):", window, Rectangle(40, 360, 200, 24))
      val fruit = ComboBox.create(
        Seq("Apple", "Banana", "Cherry", "Date"),
        window,
        Rectangle(40, 320, 220, 28)
      )

      // --- editable combo box: type or pick a colour --------------------------
      Label.create("Colour (editable):", window, Rectangle(40, 260, 200, 24))
      val colour = ComboBox.create(
        Seq("Red", "Green", "Blue"),
        window,
        Rectangle(40, 220, 220, 28),
        editable = true
      )

      // --- status line fed by every selection ---------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 160, 480, 24))

      def describe(): Unit =
        val f = fruit.selectedItem.getOrElse("none")
        val c = colour.selectedItem.getOrElse(colour.text)
        status.text = s"status: fruit=$f colour=$c"

      // Sync the status line with the initial (empty) selections.
      describe()

      // Selection events: fired when the user picks an item from the drop-down.
      fruit.onSelectionChanged: event =>
        println(
          s"[ComboBoxExample] fruit selection -> index ${event.selectedIndex} " +
            fruit.selectedItem.map(i => s"($i)").getOrElse("")
        )
        describe()
      colour.onSelectionChanged: event =>
        println(
          s"[ComboBoxExample] colour selection -> index ${event.selectedIndex} " +
            colour.selectedItem.map(i => s"($i)").getOrElse("")
        )
        describe()

      // --- programmatic selection: silent, so reconcile by hand ---------------
      val reset = Button.create("Reset to Apple", window, Rectangle(40, 100, 200, 40))
      reset.onAction: _ =>
        fruit.selectedIndex = 0
        describe()
        println("[ComboBoxExample] programmatically reset fruit to Apple")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[ComboBoxExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[ComboBoxExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[ComboBoxExample] window open — pick from the drop-downs, " +
          "or close the window to exit"
      )

    println("[ComboBoxExample] done")