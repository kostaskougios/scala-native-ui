package osui.examples

import osui.common.Rectangle
import osui.common.TreeNode
import osui.ui.Button
import osui.ui.Label
import osui.ui.Tree
import osui.ui.Ui
import osui.ui.Window

/**
 * Tree example — a hierarchical view of Greek regions and cities with a live
 * status line, showing selection-event handling, the expand / collapse state,
 * and the tree's distinctive rule that a node nested inside a collapsed branch
 * is not a visible row and cannot be picked until its branch is expanded.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.TreeExample"
 * }}}
 *
 * A tree renders [[TreeNode]]s (each a label plus the flat index of its
 * parent) as a hierarchy with disclosure triangles. Picking a node fires
 * `onSelectionChanged`. A programmatic write (`selectedIndex = ...` or
 * `text = ...`) is silent, like every other widget's programmatic write, so the
 * status line is reconciled by hand. Expanding / collapsing a branch
 * (`setExpanded`) reveals or hides its children; a hidden node cannot be
 * selected. Replacing the tree with `setNodes` collapses every node and clears
 * the selection.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a tree from a flat list of nodes (label + parent index).
 * 2. The selection event (`onSelectionChanged`) carrying the index of the
 *    newly selected node, used here for a live status line.
 * 3. Reading the current selection back (`selectedIndex` / `selectedNode`).
 * 4. The expand / collapse state (`isExpanded` / `setExpanded`).
 * 5. The expand -> reveal -> select interaction: a nested node can only be
 *    picked once its branch is expanded.
 * 6. Programmatic selection (`selectedIndex = ...`): silent, so the status
 *    line is reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object TreeExample:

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

  // The flat indices of the nodes that have children (and are therefore
  // expandable): Greece, Attica, Central Greece and North Aegean.
  private val Expandable = Nodes.indices.filter(i => Nodes.exists(_.parent == i)).toSeq

  def main(args: Array[String]): Unit =
    println("[TreeExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Tree Example", WindowWidth, WindowHeight)

      Label.create("Tree example", window, Rectangle(40, 540, 480, 28))

      // --- the tree itself ---------------------------------------------------
      Label.create("Regions of Greece:", window, Rectangle(40, 500, 300, 24))
      val regions = Tree.create(Nodes, window, Rectangle(40, 290, 540, 200))

      // --- status line fed by every selection ---------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 250, 540, 24))

      def describe(): Unit =
        val pick = regions.selectedNode.map(_.label).getOrElse("none")
        status.text = s"status: picked=$pick"

      // Sync the status line with the initial (empty) selection.
      describe()

      // Selection events: fired when the user picks a node from the tree.
      regions.onSelectionChanged: event =>
        println(
          s"[TreeExample] selection -> node ${event.selectedIndex} " +
            regions.selectedNode.map(n => s"(${n.label})").getOrElse("")
        )
        describe()

      // --- programmatic selection: silent, so reconcile by hand ---------------
      val reset = Button.create("Reset to Greece", window, Rectangle(40, 190, 200, 40))
      reset.onAction: _ =>
        regions.selectedIndex = 0
        describe()
        println("[TreeExample] programmatically reset selection to Greece")

      // --- expand / collapse every branch ------------------------------------
      val expandAll = Button.create("Expand all", window, Rectangle(40, 140, 200, 40))
      expandAll.onAction: _ =>
        Expandable.foreach(i => regions.setExpanded(i, true))
        println("[TreeExample] every branch expanded")

      val collapseAll = Button.create("Collapse all", window, Rectangle(260, 140, 200, 40))
      collapseAll.onAction: _ =>
        Expandable.foreach(i => regions.setExpanded(i, false))
        describe()
        println("[TreeExample] every branch collapsed")

      // --- the expand -> reveal -> select interaction -------------------------
      // Athens (node 2) is nested inside Attica (node 1), which starts
      // collapsed. Expanding Attica reveals Athens, which can then be selected.
      val reveal = Button.create("Reveal Athens", window, Rectangle(40, 90, 200, 40))
      reveal.onAction: _ =>
        regions.setExpanded(1, true)   // reveal Attica's children
        regions.selectedIndex = 2      // now Athens is a visible row
        describe()
        println("[TreeExample] revealed Attica and selected Athens")

      val quit = Button.create("Quit", window, Rectangle(460, 90, 120, 40))
      quit.onAction: _ =>
        println("[TreeExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[TreeExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[TreeExample] window open — expand branches and pick from the tree, " +
          "or close the window to exit"
      )

    println("[TreeExample] done")