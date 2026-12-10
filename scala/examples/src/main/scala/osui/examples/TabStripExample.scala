package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.TabStrip
import osui.ui.Ui
import osui.ui.Window

/**
 * Tab strip example — a strip of tabs with a live status line, showing
 * selection-event handling and the tab strip's text contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.TabStripExample"
 * }}}
 *
 * A tab strip shows exactly one tab at a time. Picking a tab fires
 * `onSelectionChanged`. A programmatic write (`selectedIndex = ...` or
 * `text = ...`) is silent, like every other widget's programmatic write, so the
 * status line is reconciled by hand. Because a tab strip always shows one tab,
 * it starts on the first tab (an empty strip selects nothing).
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a tab strip with a list of tab labels.
 * 2. The selection event (`onSelectionChanged`) carrying the index of the
 *    newly selected tab, used here for a live status line.
 * 3. Reading the current selection back (`selectedIndex` / `selectedTab`).
 * 4. Programmatic selection (`selectedIndex = ...`): silent, so the status
 *    line is reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object TabStripExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[TabStripExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Tab Strip Example", WindowWidth, WindowHeight)

      Label.create("Tab strip example", window, Rectangle(40, 420, 480, 28))

      // --- the strip itself ---------------------------------------------------
      Label.create("Sections:", window, Rectangle(40, 380, 200, 24))
      val strip = TabStrip.create(
        Seq("Overview", "Details", "History", "Settings"),
        window,
        Rectangle(40, 220, 480, 140)
      )

      // --- status line fed by every selection ---------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 170, 480, 24))

      def describe(): Unit =
        val pick = strip.selectedTab.getOrElse("none")
        status.text = s"status: picked=$pick"

      // Sync the status line with the initial selection (the first tab).
      describe()

      // Selection events: fired when the user picks a tab from the strip.
      strip.onSelectionChanged: event =>
        println(
          s"[TabStripExample] selection -> index ${event.selectedIndex} " +
            strip.selectedTab.map(t => s"($t)").getOrElse("")
        )
        describe()

      // --- programmatic selection: silent, so reconcile by hand ---------------
      val reset = Button.create("Reset to Overview", window, Rectangle(40, 100, 220, 40))
      reset.onAction: _ =>
        strip.selectedIndex = 0
        describe()
        println("[TabStripExample] programmatically reset selection to Overview")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[TabStripExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[TabStripExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[TabStripExample] window open — pick a tab, " +
          "or close the window to exit"
      )

    println("[TabStripExample] done")