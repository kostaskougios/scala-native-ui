package osui.examples

import osui.common.Rectangle
import osui.common.TreeNode
import osui.ui.Button
import osui.ui.Browser
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Outline / expandable list example — a columnar, Finder-style view of Greek
 * regions and cities with a live status line, showing selection-event handling
 * and the browser's distinctive behaviour: selecting a node reveals its
 * children in the next column, so a deeply nested node is reachable directly
 * (its ancestors are revealed as a side effect of the pick) without expanding
 * anything first.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.BrowserExample"
 * }}}
 *
 * A browser renders [[TreeNode]]s (each a label plus the flat index of its
 * parent) as COLUMNS instead of an indented tree. Picking a node fires
 * `onSelectionChanged` and reveals its children in the next column. A
 * programmatic write (`selectedIndex = ...` or `text = ...`) is silent, like
 * every other widget's programmatic write, so the status line is reconciled by
 * hand. Replacing the hierarchy with `setNodes` reloads the browser and clears
 * the selection.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a browser from a flat list of nodes (label + parent index).
 * 2. The selection event (`onSelectionChanged`) carrying the index of the
 *    newly selected node, used here for a live status line.
 * 3. Reading the current selection back (`selectedIndex` / `selectedNode`).
 * 4. The columnar reveal: picking a node opens its children in the next column.
 * 5. Direct deep selection: selecting a nested node reveals its ancestors, so
 *    it is reachable without expanding anything first.
 * 6. Programmatic selection (`selectedIndex = ...`): silent, so the status
 *    line is reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object BrowserExample:

  private val WindowWidth  = 620
  private val WindowHeight = 600

  // A three-level hierarchy, as a flat list of (label, parent) nodes. The flat
  // index of each node is its position in this sequence; -1 marks a root.
  //
  //   Greece (0)
  //   +- Attica (1)
  //   |  +- Athens (2)
  //   |  `- Piraeus (3)
  //   +- Central Greece (4)
  //   |  `- Delphi (5)
  //   `- North Aegean (6)
  //      `- Mytilene (7)
  private val Nodes = Seq(
    TreeNode("Greece", -1),
    TreeNode("Attica", 0),
    TreeNode("Athens", 1),
    TreeNode("Piraeus", 1),
    TreeNode("Central Greece", 0),
    TreeNode("Delphi", 4),
    TreeNode("North Aegean", 0),
    TreeNode("Mytilene", 6)
  )

  def main(args: Array[String]): Unit =
    println("[BrowserExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Browser Example", WindowWidth, WindowHeight)

      Label.create("Outline / expandable list example", window, Rectangle(40, 540, 520, 28))

      // --- the browser itself -------------------------------------------------
      Label.create("Regions of Greece:", window, Rectangle(40, 500, 300, 24))
      val regions = Browser.create(Nodes, window, Rectangle(40, 290, 540, 200))

      // --- status line fed by every selection ---------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 250, 540, 24))

      def describe(): Unit =
        val pick = regions.selectedNode.map(_.label).getOrElse("none")
        status.text = s"status: picked=$pick"

      // Sync the status line with the initial (empty) selection.
      describe()

      // Selection events: fired when the user picks a node from the browser.
      regions.onSelectionChanged: event =>
        println(
          s"[BrowserExample] selection -> node ${event.selectedIndex} " +
            regions.selectedNode.map(n => s"(${n.label})").getOrElse("")
        )
        describe()

      // --- programmatic selection: silent, so reconcile by hand ---------------
      val reset = Button.create("Reset to Greece", window, Rectangle(40, 190, 200, 40))
      reset.onAction: _ =>
        regions.selectedIndex = 0
        describe()
        println("[BrowserExample] programmatically reset selection to Greece")

      // --- the columnar reveal: picking a node opens its children -------------
      val selectAthens = Button.create("Select Athens", window, Rectangle(260, 190, 200, 40))
      selectAthens.onAction: _ =>
        // Athens (node 2) is nested two levels deep. Selecting it reveals
        // Greece -> Attica -> Athens across the columns, so the deep node is
        // reachable directly — there is nothing to expand first.
        regions.selectedIndex = 2
        describe()
        println("[BrowserExample] selected Athens, revealing its ancestors")

      val selectMytilene = Button.create("Select Mytilene", window, Rectangle(40, 140, 200, 40))
      selectMytilene.onAction: _ =>
        // Mytilene (node 7) is a deep leaf in a different branch; moving the
        // selection there shows the columns tracking the pick.
        regions.selectedIndex = 7
        describe()
        println("[BrowserExample] selected Mytilene, a deep leaf in another branch")

      val quit = Button.create("Quit", window, Rectangle(460, 90, 120, 40))
      quit.onAction: _ =>
        println("[BrowserExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[BrowserExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[BrowserExample] window open — pick from the browser columns, " +
          "or close the window to exit"
      )

    println("[BrowserExample] done")