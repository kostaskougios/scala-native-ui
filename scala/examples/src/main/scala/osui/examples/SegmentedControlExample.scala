package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.SegmentedControl
import osui.ui.Ui
import osui.ui.Window

/**
 * Segmented control example — a view-mode picker with a live status line,
 * showing selection-event handling and the segmented control's text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.SegmentedControlExample"
 * }}}
 *
 * A segmented control presents a row of labelled segments of which the user
 * picks exactly one. Picking a segment fires `onSelectionChanged`. A
 * programmatic write (`selectedIndex = ...` or `text = ...`) is silent, like
 * every other widget's programmatic write, so the status line is reconciled by
 * hand.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a segmented control with a row of segments.
 * 2. The selection event (`onSelectionChanged`) carrying the index of the
 *    newly selected segment, used here for a live status line.
 * 3. Reading the current selection back (`selectedIndex` / `selectedSegment`).
 * 4. Programmatic selection (`selectedIndex = ...`): silent, so the status
 *    line is reconciled by hand.
 * 5. Replacing the segment list: the selection is cleared.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object SegmentedControlExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[SegmentedControlExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Segmented Control Example", WindowWidth, WindowHeight)

      Label.create("Segmented control example", window, Rectangle(40, 420, 480, 28))

      // --- the segmented control itself --------------------------------------
      Label.create("View mode:", window, Rectangle(40, 380, 200, 24))
      val modes = SegmentedControl.create(
        Seq("Icons", "List", "Details", "Compact"),
        window,
        Rectangle(40, 330, 320, 28)
      )

      // --- status line fed by every selection ---------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 280, 480, 24))

      def describe(): Unit =
        val pick = modes.selectedSegment.getOrElse("none")
        status.text = s"status: mode=$pick"

      // Sync the status line with the initial (empty) selection.
      describe()

      // Selection events: fired when the user picks a segment.
      modes.onSelectionChanged: event =>
        println(
          s"[SegmentedControlExample] selection -> index ${event.selectedIndex} " +
            modes.selectedSegment.map(m => s"($m)").getOrElse("")
        )
        describe()

      // --- programmatic selection: silent, so reconcile by hand ---------------
      val reset = Button.create("Reset to Icons", window, Rectangle(40, 220, 200, 40))
      reset.onAction: _ =>
        modes.selectedIndex = 0
        describe()
        println("[SegmentedControlExample] programmatically reset selection to Icons")

      // --- replacing the segments clears the selection ------------------------
      val regroup = Button.create("Regroup (clears selection)", window, Rectangle(40, 160, 260, 40))
      regroup.onAction: _ =>
        modes.setSegments(Seq("Grid", "Flow", "Stack"))
        describe()
        println("[SegmentedControlExample] replaced segments — selection cleared")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[SegmentedControlExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[SegmentedControlExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[SegmentedControlExample] window open — pick a segment, " +
          "or close the window to exit"
      )

    println("[SegmentedControlExample] done")