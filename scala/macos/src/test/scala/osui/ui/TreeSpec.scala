package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle
import osui.common.TreeNode
import osui.common.VerticalAlignment

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed tree against a real AppKit hierarchical NSOutlineView:
 * the node hierarchy (round-trips, replacement semantics), the expand/collapse
 * state, the selected node (read straight off the tree as a flat index), the
 * text contract (selected node's label / first-match write), enabled/
 * visibility, bounds, and the selection-change event (fired for a user pick,
 * silent for a programmatic write, isolated from every other selection widget
 * in the window), and the item-activation event (fired for a double-click on
 * a node, ignored for a node hidden inside a collapsed branch).
 *
 * The distinctive tree behaviour — a node nested inside a collapsed branch is
 * not a visible row and cannot be picked until its branch is expanded — is
 * pinned down explicitly.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class TreeSpec extends AnyFlatSpec with Matchers:

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "osui-test-ui")
      t.setDaemon(true)
      t
  )

  /** Run `body` on the UI thread, propagating any exception to the caller. */
  private def onUi[T](body: => T): T =
    val result = new AtomicReference[Any](null)
    val error = new AtomicReference[Throwable](null)
    val latch = new CountDownLatch(1)
    val task = new Runnable:
      def run(): Unit =
        try
          result.set(body)
        catch
          case t if NonFatal(t) => error.set(t)
        finally
          latch.countDown()
    ui.submit(task)
    if !latch.await(30, TimeUnit.SECONDS) then
      throw new AssertionError("Timed out waiting for UI thread task")
    val e = error.get()
    if e != null then throw new RuntimeException(e)
    result.get().asInstanceOf[T]

  /** Boots the shared NSApplication exactly once per JVM. */
  private def startApp(): Long = onUi(Ui.start())

  // Root A (0) with two children, and Root B (3) a leaf. Node 0 is the only
  // expandable node; nodes 1 and 2 are hidden until node 0 is expanded.
  private val Nodes = Seq(
    TreeNode("Root A", -1),
    TreeNode("Child A1", 0),
    TreeNode("Child A2", 0),
    TreeNode("Root B", -1)
  )

  private val Cities = Seq(Seq("Athens", "3,706,991"), Seq("Berlin", "3,644,826"))

  "Tree" should "create a native tree with the given nodes" in:
    startApp()
    onUi:
      val win = Window.create("Tree Test", 340, 280)
      val tree = Tree.create(Nodes, win)
      tree.id should not be 0L
      tree.nodes.toList shouldBe Nodes.toList
      tree.selectedIndex shouldBe -1
      tree.selectedNode shouldBe empty
      // A freshly created tree starts with every node collapsed.
      tree.isExpanded(0) shouldBe false

  it should "replace its nodes and clear the selection" in:
    startApp()
    onUi:
      val win = Window.create("Tree Replace Test", 340, 280)
      val tree = Tree.create(Nodes, win)
      tree.selectedIndex = 0
      tree.selectedIndex shouldBe 0
      val replaced = Seq(TreeNode("X", -1), TreeNode("Y", 0))
      tree.setNodes(replaced)
      tree.nodes.toList shouldBe replaced.toList
      // A replaced tree starts with nothing selected.
      tree.selectedIndex shouldBe -1
      tree.selectedNode shouldBe empty

  it should "round-trip the expand / collapse state" in:
    startApp()
    onUi:
      val win = Window.create("Tree Expand Test", 340, 280)
      val tree = Tree.create(Nodes, win)
      tree.isExpanded(0) shouldBe false
      tree.setExpanded(0, true)
      tree.isExpanded(0) shouldBe true
      tree.setExpanded(0, false)
      tree.isExpanded(0) shouldBe false
      // An out-of-range index is not expanded.
      tree.isExpanded(99) shouldBe false

  it should "select a node programmatically and read it back" in:
    startApp()
    onUi:
      val win = Window.create("Tree Select Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      tree.selectedIndex = 0
      tree.selectedIndex shouldBe 0
      tree.selectedNode shouldBe Some(TreeNode("Root A", -1))

      // An out-of-range index is ignored, and a tree cannot be deselected.
      tree.selectedIndex = 99
      tree.selectedIndex shouldBe 0
      tree.selectedIndex = -1
      tree.selectedIndex shouldBe 0

  it should "only select a node once its branch is expanded" in:
    startApp()
    onUi:
      val win = Window.create("Tree Nested Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      // Child A1 (node 1) is nested inside Root A (node 0), which starts
      // collapsed, so it is not a visible row and cannot be picked yet.
      tree.selectedIndex = 1
      tree.selectedIndex shouldBe -1

      // Expanding the branch reveals the child, which can now be selected.
      tree.setExpanded(0, true)
      tree.selectedIndex = 1
      tree.selectedIndex shouldBe 1
      tree.selectedNode shouldBe Some(TreeNode("Child A1", 0))

  it should "round-trip its value as text" in:
    startApp()
    onUi:
      val win = Window.create("Tree Text Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      // Nothing selected: no value.
      tree.text shouldBe ""

      tree.selectedIndex = 0
      tree.text shouldBe "Root A"

      // Writing the text selects the first matching node, silently. (Root B is
      // a visible root, so the write lands.)
      tree.text = "Root B"
      tree.selectedIndex shouldBe 3
      tree.text shouldBe "Root B"

      // Writing text that matches nothing is ignored.
      tree.text = "no such node"
      tree.selectedIndex shouldBe 3

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Tree Enabled Test", 340, 280)
      val tree = Tree.create(Nodes, win)
      tree.isEnabled shouldBe true
      tree.setEnabled(false)
      tree.isEnabled shouldBe false
      tree.setEnabled(true)
      tree.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Tree Visible Test", 340, 280)
      val tree = Tree.create(Nodes, win)
      tree.isVisible shouldBe true
      tree.setVisible(false)
      tree.isVisible shouldBe false
      tree.setVisible(true)
      tree.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Tree Bounds Test", 340, 280)
      val tree = Tree.create(Nodes, win, Rectangle(10, 20, 240, 140))

      val b = tree.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 240
      b.height shouldBe 140

      tree.setBounds(Rectangle(30, 40, 260, 160))
      val moved = tree.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 260
      moved.height shouldBe 160

  it should "round-trip vertical label alignment through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Tree Alignment Test", 340, 280)
      val tree = Tree.create(Nodes, win)
      tree.verticalAlignment shouldBe VerticalAlignment.Center

      Seq(VerticalAlignment.Top, VerticalAlignment.Center, VerticalAlignment.Bottom).foreach:
        alignment =>
          tree.verticalAlignment = alignment
          tree.verticalAlignment shouldBe alignment

  it should "fire a selection event when the user picks a node" in:
    startApp()
    onUi:
      val win = Window.create("Tree SelEvent Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      var fired = 0
      var seenId = -1L
      var seenIndex = -2
      tree.onSelectionChanged: e =>
        fired += 1
        seenId = e.componentId
        seenIndex = e.selectedIndex

      Ui.simulateTreeSelect(tree, 0)

      fired shouldBe 1
      seenId shouldBe tree.id
      seenIndex shouldBe 0
      tree.selectedIndex shouldBe 0

  it should "fire a selection event for each new pick" in:
    startApp()
    onUi:
      val win = Window.create("Tree SelEventSeq Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      val seen = new AtomicInteger(-2)
      val fired = new AtomicInteger(0)
      tree.onSelectionChanged: e =>
        fired.incrementAndGet()
        seen.set(e.selectedIndex)

      Ui.simulateTreeSelect(tree, 0)
      fired.get() shouldBe 1
      seen.get() shouldBe 0

      Ui.simulateTreeSelect(tree, 3)
      fired.get() shouldBe 2
      seen.get() shouldBe 3

  it should "not fire an event when the same node is picked twice" in:
    startApp()
    onUi:
      val win = Window.create("Tree SelEventDedupe Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      val fired = new AtomicInteger(0)
      tree.onSelectionChanged(_ => fired.incrementAndGet())

      Ui.simulateTreeSelect(tree, 0)
      fired.get() shouldBe 1

      // AppKit does not report a re-pick of the already-selected node.
      Ui.simulateTreeSelect(tree, 0)
      fired.get() shouldBe 1

  it should "not fire events when the selection is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Tree Silent Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      val fired = new AtomicInteger(0)
      tree.onSelectionChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      tree.selectedIndex = 0
      fired.get() shouldBe 0
      tree.selectedIndex shouldBe 0

      // Neither does writing the text.
      tree.text = "Root B"
      fired.get() shouldBe 0
      tree.selectedIndex shouldBe 3

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Tree MultiListener Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      tree.onSelectionChanged(_ => first.incrementAndGet())
      tree.onSelectionChanged(_ => second.incrementAndGet())

      Ui.simulateTreeSelect(tree, 0)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Tree Off Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = tree.onSelectionChanged(_ => kept.incrementAndGet())
      val removedSub = tree.onSelectionChanged(_ => removed.incrementAndGet())

      tree.offSelectionChanged(removedSub)

      Ui.simulateTreeSelect(tree, 0)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      tree.offSelectionChanged(keptSub)
      Ui.simulateTreeSelect(tree, 3)

      kept.get() shouldBe 1

  it should "not fire an event for a different tree" in:
    startApp()
    onUi:
      val win = Window.create("Tree Isolation Test", 340, 340)
      val a = Tree.create(Nodes, win, Rectangle(20, 180, 240, 120))
      val b = Tree.create(Nodes, win, Rectangle(20, 40, 240, 120))

      val hits = new AtomicInteger(0)
      a.onSelectionChanged(_ => hits.incrementAndGet())

      Ui.simulateTreeSelect(b, 0)
      hits.get() shouldBe 0

      Ui.simulateTreeSelect(a, 0)
      hits.get() shouldBe 1

  it should "not share events with a table in one window" in:
    startApp()
    onUi:
      val win = Window.create("Tree VsTable Test", 340, 340)
      val tree = Tree.create(Nodes, win, Rectangle(20, 180, 240, 120))
      val table = Table.create(Seq("City"), Cities, win, Rectangle(20, 40, 240, 120))

      val treeHits = new AtomicInteger(0)
      val tableHits = new AtomicInteger(0)
      tree.onSelectionChanged(_ => treeHits.incrementAndGet())
      table.onSelectionChanged(_ => tableHits.incrementAndGet())

      // The tree and the table share the selection dispatch but keep their
      // events separate by native handle.
      Ui.simulateTableSelect(table, 1)
      treeHits.get() shouldBe 0
      tableHits.get() shouldBe 1

      Ui.simulateTreeSelect(tree, 0)
      treeHits.get() shouldBe 1
      tableHits.get() shouldBe 1

  it should "coexist with a list box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Tree MixedWidgets Test", 340, 400)
      val tree = Tree.create(Nodes, win, Rectangle(20, 280, 240, 100))
      val list = ListBox.create(Seq("Tea", "Coffee"), win, Rectangle(20, 160, 240, 100))
      val label = Label.create("pick a node", win, Rectangle(20, 130, 240, 24))
      val box = CheckBox.create("extra", win, Rectangle(20, 100, 240, 24))
      val button = Button.create("Go", win, Rectangle(20, 40, 140, 40))

      tree.onSelectionChanged(e => label.text = s"chose ${tree.nodes(e.selectedIndex).label}")
      list.onSelectionChanged(_ => ())
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateTreeSelect(tree, 0)
      label.text shouldBe "chose Root A"
      tree.selectedIndex shouldBe 0

  // --- item activation (double-click) -----------------------------------------

  it should "fire an activation event when the user double-clicks a node" in:
    startApp()
    onUi:
      val win = Window.create("Tree Activate Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      var fired = 0
      var seenId = -1L
      var seenIndex = -2
      tree.onItemActivated: e =>
        fired += 1
        seenId = e.componentId
        seenIndex = e.index

      Ui.simulateTreeActivate(tree, 0)

      fired shouldBe 1
      seenId shouldBe tree.id
      seenIndex shouldBe 0

  it should "fire an activation event for each double-clicked node" in:
    startApp()
    onUi:
      val win = Window.create("Tree ActivateSeq Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      val seen = new AtomicInteger(-2)
      val fired = new AtomicInteger(0)
      tree.onItemActivated: e =>
        fired.incrementAndGet()
        seen.set(e.index)

      Ui.simulateTreeActivate(tree, 0)
      fired.get() shouldBe 1
      seen.get() shouldBe 0

      Ui.simulateTreeActivate(tree, 3)
      fired.get() shouldBe 2
      seen.get() shouldBe 3

  it should "not fire an activation event for a node hidden in a collapsed branch" in:
    startApp()
    onUi:
      val win = Window.create("Tree ActivateHidden Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      val fired = new AtomicInteger(0)
      tree.onItemActivated(_ => fired.incrementAndGet())

      // Child A1 (index 1) is not a visible row until Root A is expanded, so
      // there is nothing to double-click and the activation is ignored.
      Ui.simulateTreeActivate(tree, 1)
      fired.get() shouldBe 0

      tree.setExpanded(0, true)
      Ui.simulateTreeActivate(tree, 1)
      fired.get() shouldBe 1

  it should "not fire an activation event for a different tree" in:
    startApp()
    onUi:
      val win = Window.create("Tree ActivateIsolation Test", 340, 340)
      val a = Tree.create(Nodes, win, Rectangle(20, 180, 240, 120))
      val b = Tree.create(Nodes, win, Rectangle(20, 40, 240, 120))

      val hits = new AtomicInteger(0)
      a.onItemActivated(_ => hits.incrementAndGet())

      Ui.simulateTreeActivate(b, 0)
      hits.get() shouldBe 0

      Ui.simulateTreeActivate(a, 0)
      hits.get() shouldBe 1

  it should "stop notifying an activation listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Tree ActivateRemove Test", 340, 280)
      val tree = Tree.create(Nodes, win)

      val dropped = new AtomicInteger(0)
      val kept = new AtomicInteger(0)
      val droppedSub = tree.onItemActivated(_ => dropped.incrementAndGet())
      tree.onItemActivated(_ => kept.incrementAndGet())

      tree.offItemActivated(droppedSub)
      Ui.simulateTreeActivate(tree, 0)

      dropped.get() shouldBe 0
      kept.get() shouldBe 1