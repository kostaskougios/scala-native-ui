package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle
import osui.common.TreeNode

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed browser against a real AppKit columnar NSBrowser:
 * the node hierarchy (round-trips, replacement semantics), the selected node
 * (read straight off the browser as a flat index), the text contract (selected
 * node's label / first-match write), enabled / visibility, bounds, and the
 * selection-change event (fired for a user pick, silent for a programmatic
 * write, isolated from every other selection widget in the window).
 *
 * The distinctive browser behaviour — selecting a deeply nested node reveals
 * its ancestors (the columns load as each ancestor is selected), so a node is
 * reachable without expanding anything first — is pinned down explicitly, in
 * contrast to the tree where a node hidden inside a collapsed branch cannot be
 * picked until its branch is expanded.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class BrowserSpec extends AnyFlatSpec with Matchers:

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

  // Greece (0) with Attica (1) and Crete (3) beneath it, Athens (2) beneath
  // Attica, and Germany (4) a leaf root. Athens is the deepest node, so
  // selecting it exercises the ancestor-reveal chain walk.
  private val Nodes = Seq(
    TreeNode("Greece", -1),
    TreeNode("Attica", 0),
    TreeNode("Athens", 1),
    TreeNode("Crete", 0),
    TreeNode("Germany", -1)
  )

  "Browser" should "create a native browser with the given nodes" in:
    startApp()
    onUi:
      val win = Window.create("Browser Test", 420, 280)
      val browser = Browser.create(Nodes, win)
      browser.id should not be 0L
      browser.nodes.toList shouldBe Nodes.toList
      browser.selectedIndex shouldBe -1
      browser.selectedNode shouldBe empty

  it should "replace its nodes and clear the selection" in:
    startApp()
    onUi:
      val win = Window.create("Browser Replace Test", 420, 280)
      val browser = Browser.create(Nodes, win)
      browser.selectedIndex = 0
      browser.selectedIndex shouldBe 0
      val replaced = Seq(TreeNode("X", -1), TreeNode("Y", 0))
      browser.setNodes(replaced)
      browser.nodes.toList shouldBe replaced.toList
      // A replaced browser reloads and starts with nothing selected.
      browser.selectedIndex shouldBe -1
      browser.selectedNode shouldBe empty

  it should "select a node programmatically and read it back" in:
    startApp()
    onUi:
      val win = Window.create("Browser Select Test", 420, 280)
      val browser = Browser.create(Nodes, win)

      browser.selectedIndex = 0
      browser.selectedIndex shouldBe 0
      browser.selectedNode shouldBe Some(TreeNode("Greece", -1))

      // An out-of-range index is ignored, and a browser cannot be deselected.
      browser.selectedIndex = 99
      browser.selectedIndex shouldBe 0
      browser.selectedIndex = -1
      browser.selectedIndex shouldBe 0

  it should "select a deeply nested node, revealing its ancestors" in:
    startApp()
    onUi:
      val win = Window.create("Browser Deep Test", 420, 280)
      val browser = Browser.create(Nodes, win)

      // Athens (node 2) is nested two levels deep. Unlike the tree, where a
      // node hidden inside a collapsed branch cannot be picked until its
      // branch is expanded, the browser reveals the ancestors as a side effect
      // of the pick, so the node is reachable directly.
      browser.selectedIndex = 2
      browser.selectedIndex shouldBe 2
      browser.selectedNode shouldBe Some(TreeNode("Athens", 1))

  it should "select a node at each depth of the hierarchy" in:
    startApp()
    onUi:
      val win = Window.create("Browser Depth Test", 420, 280)
      val browser = Browser.create(Nodes, win)

      browser.selectedIndex = 0
      browser.selectedIndex shouldBe 0
      browser.selectedIndex = 1
      browser.selectedIndex shouldBe 1
      browser.selectedIndex = 2
      browser.selectedIndex shouldBe 2
      // A leaf root is selectable too, and moves the selection back up.
      browser.selectedIndex = 4
      browser.selectedIndex shouldBe 4
      browser.selectedNode shouldBe Some(TreeNode("Germany", -1))

  it should "round-trip its value as text" in:
    startApp()
    onUi:
      val win = Window.create("Browser Text Test", 420, 280)
      val browser = Browser.create(Nodes, win)

      // Nothing selected: no value.
      browser.text shouldBe ""

      browser.selectedIndex = 0
      browser.text shouldBe "Greece"

      // Writing the text selects the first matching node, silently. (Crete is
      // a visible node, so the write lands.)
      browser.text = "Crete"
      browser.selectedIndex shouldBe 3
      browser.text shouldBe "Crete"

      // Writing text that matches nothing is ignored.
      browser.text = "no such node"
      browser.selectedIndex shouldBe 3

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Browser Enabled Test", 420, 280)
      val browser = Browser.create(Nodes, win)
      browser.isEnabled shouldBe true
      browser.setEnabled(false)
      browser.isEnabled shouldBe false
      browser.setEnabled(true)
      browser.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Browser Visible Test", 420, 280)
      val browser = Browser.create(Nodes, win)
      browser.isVisible shouldBe true
      browser.setVisible(false)
      browser.isVisible shouldBe false
      browser.setVisible(true)
      browser.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Browser Bounds Test", 420, 280)
      val browser = Browser.create(Nodes, win, Rectangle(10, 20, 300, 160))

      val b = browser.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 300
      b.height shouldBe 160

      browser.setBounds(Rectangle(30, 40, 320, 180))
      val moved = browser.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 320
      moved.height shouldBe 180

  it should "fire a selection event when the user picks a node" in:
    startApp()
    onUi:
      val win = Window.create("Browser SelEvent Test", 420, 280)
      val browser = Browser.create(Nodes, win)

      var fired = 0
      var seenId = -1L
      var seenIndex = -2
      browser.onSelectionChanged: e =>
        fired += 1
        seenId = e.componentId
        seenIndex = e.selectedIndex

      Ui.simulateBrowserSelect(browser, 0)

      fired shouldBe 1
      seenId shouldBe browser.id
      seenIndex shouldBe 0
      browser.selectedIndex shouldBe 0

  it should "fire a selection event for each new pick" in:
    startApp()
    onUi:
      val win = Window.create("Browser SelEventSeq Test", 420, 280)
      val browser = Browser.create(Nodes, win)

      val seen = new AtomicInteger(-2)
      val fired = new AtomicInteger(0)
      browser.onSelectionChanged: e =>
        fired.incrementAndGet()
        seen.set(e.selectedIndex)

      Ui.simulateBrowserSelect(browser, 0)
      fired.get() shouldBe 1
      seen.get() shouldBe 0

      Ui.simulateBrowserSelect(browser, 4)
      fired.get() shouldBe 2
      seen.get() shouldBe 4

  it should "not fire an event when the same node is picked twice" in:
    startApp()
    onUi:
      val win = Window.create("Browser SelEventDedupe Test", 420, 280)
      val browser = Browser.create(Nodes, win)

      val fired = new AtomicInteger(0)
      browser.onSelectionChanged(_ => fired.incrementAndGet())

      Ui.simulateBrowserSelect(browser, 0)
      fired.get() shouldBe 1

      // A re-pick of the already-selected node is not reported.
      Ui.simulateBrowserSelect(browser, 0)
      fired.get() shouldBe 1

  it should "not fire events when the selection is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Browser Silent Test", 420, 280)
      val browser = Browser.create(Nodes, win)

      val fired = new AtomicInteger(0)
      browser.onSelectionChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      browser.selectedIndex = 0
      fired.get() shouldBe 0
      browser.selectedIndex shouldBe 0

      // Neither does writing the text.
      browser.text = "Crete"
      fired.get() shouldBe 0
      browser.selectedIndex shouldBe 3

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Browser MultiListener Test", 420, 280)
      val browser = Browser.create(Nodes, win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      browser.onSelectionChanged(_ => first.incrementAndGet())
      browser.onSelectionChanged(_ => second.incrementAndGet())

      Ui.simulateBrowserSelect(browser, 0)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Browser Off Test", 420, 280)
      val browser = Browser.create(Nodes, win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = browser.onSelectionChanged(_ => kept.incrementAndGet())
      val removedSub = browser.onSelectionChanged(_ => removed.incrementAndGet())

      browser.offSelectionChanged(removedSub)

      Ui.simulateBrowserSelect(browser, 0)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      browser.offSelectionChanged(keptSub)
      Ui.simulateBrowserSelect(browser, 4)

      kept.get() shouldBe 1

  it should "not fire an event for a different browser" in:
    startApp()
    onUi:
      val win = Window.create("Browser Isolation Test", 420, 420)
      val a = Browser.create(Nodes, win, Rectangle(20, 220, 300, 140))
      val b = Browser.create(Nodes, win, Rectangle(20, 40, 300, 140))

      val hits = new AtomicInteger(0)
      a.onSelectionChanged(_ => hits.incrementAndGet())

      Ui.simulateBrowserSelect(b, 0)
      hits.get() shouldBe 0

      Ui.simulateBrowserSelect(a, 0)
      hits.get() shouldBe 1

  it should "not share events with a tree in one window" in:
    startApp()
    onUi:
      val win = Window.create("Browser VsTree Test", 420, 420)
      val treeNodes = Seq(
        TreeNode("Root A", -1),
        TreeNode("Child A1", 0),
        TreeNode("Child A2", 0),
        TreeNode("Root B", -1)
      )
      val browser = Browser.create(Nodes, win, Rectangle(20, 220, 300, 140))
      val tree = Tree.create(treeNodes, win, Rectangle(20, 40, 300, 140))

      val browserHits = new AtomicInteger(0)
      val treeHits = new AtomicInteger(0)
      browser.onSelectionChanged(_ => browserHits.incrementAndGet())
      tree.onSelectionChanged(_ => treeHits.incrementAndGet())

      // The browser and the tree share the selection dispatch but keep their
      // events separate by native handle.
      Ui.simulateTreeSelect(tree, 0)
      browserHits.get() shouldBe 0
      treeHits.get() shouldBe 1

      Ui.simulateBrowserSelect(browser, 0)
      browserHits.get() shouldBe 1
      treeHits.get() shouldBe 1

  it should "coexist with a list box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Browser MixedWidgets Test", 420, 480)
      val browser = Browser.create(Nodes, win, Rectangle(20, 340, 300, 120))
      val list = ListBox.create(Seq("Tea", "Coffee"), win, Rectangle(20, 200, 300, 120))
      val label = Label.create("pick a node", win, Rectangle(20, 170, 300, 24))
      val box = CheckBox.create("extra", win, Rectangle(20, 140, 300, 24))
      val button = Button.create("Go", win, Rectangle(20, 40, 140, 40))

      browser.onSelectionChanged(e => label.text = s"chose ${browser.nodes(e.selectedIndex).label}")
      list.onSelectionChanged(_ => ())
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateBrowserSelect(browser, 0)
      label.text shouldBe "chose Greece"
      browser.selectedIndex shouldBe 0