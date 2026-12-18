package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.BeforeAndAfterEach
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle
import osui.common.VerticalAlignment

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed tab strip against a real AppKit NSTabView: tabs, the
 * selected index (read straight off the tab view), the text contract (selected
 * tab label / first-match write), enabled/visibility, bounds, and the
 * selection-change event (fired for a user pick, silent for a programmatic
 * write).
 *
 * A tab strip always shows exactly one tab, so replacing the tab list selects
 * the first tab (an empty list selects nothing) — the distinctive behaviour this
 * suite pins down, alongside the list-box-style selection contract.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class TabStripSpec extends AnyFlatSpec with Matchers with BeforeAndAfterEach:

  override protected def afterEach(): Unit =
    try Window.closeAllForTests()
    finally super.afterEach()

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

  "TabStrip" should "create a native tab strip with the given tabs" in:
    startApp()
    onUi:
      val win = Window.create("Tab Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha", "Beta", "Gamma"), win)
      strip.id should not be 0L
      strip.tabs.toList shouldBe List("Alpha", "Beta", "Gamma")
      // A tab strip always shows exactly one tab: the first is selected.
      strip.selectedIndex shouldBe 0
      strip.selectedTab shouldBe Some("Alpha")

  it should "create an empty tab strip with nothing selected" in:
    startApp()
    onUi:
      val win = Window.create("Tab Empty Test", 320, 240)
      val strip = TabStrip.create(Seq.empty, win)
      strip.tabs.toList shouldBe empty
      strip.selectedIndex shouldBe -1
      strip.selectedTab shouldBe empty

  it should "update and read back its tabs" in:
    startApp()
    onUi:
      val win = Window.create("Tab Tabs Test", 320, 240)
      val strip = TabStrip.create(Seq("One"), win)
      strip.setTabs(Seq("X", "Y", "Z"))
      strip.tabs.toList shouldBe List("X", "Y", "Z")
      // Replacing the tabs selects the first one.
      strip.selectedIndex shouldBe 0
      strip.selectedTab shouldBe Some("X")

  it should "select the first tab when the list is replaced" in:
    startApp()
    onUi:
      val win = Window.create("Tab Rebuild Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha", "Beta", "Gamma"), win)
      strip.selectedIndex = 2
      strip.selectedIndex shouldBe 2
      strip.setTabs(Seq("One", "Two"))
      // The old selection is gone; the first of the new list is selected.
      strip.selectedIndex shouldBe 0
      strip.selectedTab shouldBe Some("One")

  it should "select a tab programmatically and read it back" in:
    startApp()
    onUi:
      val win = Window.create("Tab Select Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha", "Beta", "Gamma"), win)

      strip.selectedIndex = 1
      strip.selectedIndex shouldBe 1
      strip.selectedTab shouldBe Some("Beta")

      // An out-of-range index is ignored, and a tab strip cannot be deselected.
      strip.selectedIndex = 5
      strip.selectedIndex shouldBe 1
      strip.selectedIndex = -1
      strip.selectedIndex shouldBe 1

  it should "round-trip its value as text" in:
    startApp()
    onUi:
      val win = Window.create("Tab Text Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha", "Beta"), win)

      // The first tab is selected, so the value is its label.
      strip.text shouldBe "Alpha"

      strip.selectedIndex = 1
      strip.text shouldBe "Beta"

      // Writing the text selects the first matching tab, silently.
      strip.text = "Alpha"
      strip.selectedIndex shouldBe 0
      strip.text shouldBe "Alpha"

      // Writing text that matches nothing is ignored.
      strip.text = "no such tab"
      strip.selectedIndex shouldBe 0

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Tab Enabled Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha"), win)
      strip.isEnabled shouldBe true
      strip.setEnabled(false)
      strip.isEnabled shouldBe false
      strip.setEnabled(true)
      strip.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Tab Visible Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha"), win)
      strip.isVisible shouldBe true
      strip.setVisible(false)
      strip.isVisible shouldBe false
      strip.setVisible(true)
      strip.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Tab Bounds Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha"), win, Rectangle(10, 20, 240, 140))

      val b = strip.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 240
      b.height shouldBe 140

      strip.setBounds(Rectangle(30, 40, 260, 160))
      val moved = strip.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 260
      moved.height shouldBe 160

  it should "round-trip vertical text alignment through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Tab Alignment Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha"), win)
      strip.verticalAlignment shouldBe VerticalAlignment.Center

      Seq(VerticalAlignment.Top, VerticalAlignment.Center, VerticalAlignment.Bottom).foreach:
        alignment =>
          strip.verticalAlignment = alignment
          strip.verticalAlignment shouldBe alignment

  it should "fire a selection event when the user picks a tab" in:
    startApp()
    onUi:
      val win = Window.create("Tab SelEvent Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha", "Beta", "Gamma"), win)

      var fired = 0
      var seenId = -1L
      var seenIndex = -2
      strip.onSelectionChanged: e =>
        fired += 1
        seenId = e.componentId
        seenIndex = e.selectedIndex

      Ui.simulateTabStripSelect(strip, 1)

      fired shouldBe 1
      seenId shouldBe strip.id
      seenIndex shouldBe 1
      strip.selectedIndex shouldBe 1

  it should "fire a selection event for each new pick" in:
    startApp()
    onUi:
      val win = Window.create("Tab SelEventSeq Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha", "Beta", "Gamma"), win)

      val seen = new AtomicInteger(-2)
      val fired = new AtomicInteger(0)
      strip.onSelectionChanged: e =>
        fired.incrementAndGet()
        seen.set(e.selectedIndex)

      // The strip starts on tab 0, so the first fresh pick is tab 1.
      Ui.simulateTabStripSelect(strip, 1)
      fired.get() shouldBe 1
      seen.get() shouldBe 1

      Ui.simulateTabStripSelect(strip, 2)
      fired.get() shouldBe 2
      seen.get() shouldBe 2

  it should "not fire an event when the same tab is picked twice" in:
    startApp()
    onUi:
      val win = Window.create("Tab SelEventDedupe Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha", "Beta", "Gamma"), win)

      val fired = new AtomicInteger(0)
      strip.onSelectionChanged(_ => fired.incrementAndGet())

      Ui.simulateTabStripSelect(strip, 1)
      fired.get() shouldBe 1

      // AppKit does not report a re-pick of the already-selected tab.
      Ui.simulateTabStripSelect(strip, 1)
      fired.get() shouldBe 1

  it should "not fire events when the selection is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Tab Silent Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha", "Beta", "Gamma"), win)

      val fired = new AtomicInteger(0)
      strip.onSelectionChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      strip.selectedIndex = 1
      fired.get() shouldBe 0
      strip.selectedIndex shouldBe 1

      // Neither does writing the text.
      strip.text = "Gamma"
      fired.get() shouldBe 0
      strip.selectedIndex shouldBe 2

  it should "route hit-testing in its strip bounds to the tab view" in:
    startApp()
    onUi:
      val win = Window.create("Tab Hit Test", 320, 240)
      val strip = TabStrip.create(
        Seq("Alpha", "Beta"),
        win,
        Rectangle(20, 20, 240, 28)
      )
      win.open()

      strip.bridge.nTabStripHitTestIsSelf(strip.nativeHandle, 230, 0) shouldBe true
      strip.bridge.nTabStripHitTestIsSelf(strip.nativeHandle, 230, 27) shouldBe true
      strip.bridge.nTabStripHitTestIsSelf(strip.nativeHandle, 230, 30) shouldBe false

  it should "select a tab from anywhere vertically in its strip" in:
    startApp()
    onUi:
      val win = Window.create("Tab Mouse Test", 320, 240)
      val strip = TabStrip.create(
        Seq("Alpha", "Beta"),
        win,
        Rectangle(20, 20, 240, 28)
      )
      win.open()

      for y <- 0 until 28 do
        val next = if strip.selectedIndex == 0 then 1 else 0
        strip.bridge.nSimulateTabStripMouseDown(strip.nativeHandle, next, y)
        withClue(s"at local y=$y: ")(strip.selectedIndex shouldBe next)

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Tab MultiListener Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha", "Beta"), win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      strip.onSelectionChanged(_ => first.incrementAndGet())
      strip.onSelectionChanged(_ => second.incrementAndGet())

      Ui.simulateTabStripSelect(strip, 1)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Tab Off Test", 320, 240)
      val strip = TabStrip.create(Seq("Alpha", "Beta"), win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = strip.onSelectionChanged(_ => kept.incrementAndGet())
      val removedSub = strip.onSelectionChanged(_ => removed.incrementAndGet())

      strip.offSelectionChanged(removedSub)

      Ui.simulateTabStripSelect(strip, 1)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      strip.offSelectionChanged(keptSub)
      Ui.simulateTabStripSelect(strip, 0)

      kept.get() shouldBe 1

  it should "not fire an event for a different tab strip" in:
    startApp()
    onUi:
      val win = Window.create("Tab Isolation Test", 320, 320)
      val a = TabStrip.create(Seq("A1", "A2"), win, Rectangle(20, 200, 200, 100))
      val b = TabStrip.create(Seq("B1", "B2"), win, Rectangle(20, 80, 200, 100))

      val hits = new AtomicInteger(0)
      a.onSelectionChanged(_ => hits.incrementAndGet())

      Ui.simulateTabStripSelect(b, 1)
      hits.get() shouldBe 0

      Ui.simulateTabStripSelect(a, 1)
      hits.get() shouldBe 1

  it should "coexist with a list box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Tab MixedWidgets Test", 320, 360)
      val strip = TabStrip.create(Seq("Tea", "Coffee"), win, Rectangle(20, 240, 200, 100))
      val list = ListBox.create(Seq("Milk", "Water"), win, Rectangle(20, 180, 200, 40))
      val label = Label.create("pick a drink", win, Rectangle(20, 150, 200, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 120, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 60, 140, 40))

      strip.onSelectionChanged(e => label.text = s"chose ${strip.tabs(e.selectedIndex)}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateTabStripSelect(strip, 1)
      label.text shouldBe "chose Coffee"
      strip.selectedIndex shouldBe 1
      list.selectedIndex shouldBe -1