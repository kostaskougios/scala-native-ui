package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed segmented control against a real AppKit
 * NSSegmentedControl: segments, the selected index (read straight off the
 * control), the text contract (selected segment / first-match write),
 * enabled/visibility, bounds, and the selection-change event (fired for a user
 * pick, silent for a programmatic write and for a re-pick).
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class SegmentedControlSpec extends AnyFlatSpec with Matchers:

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

  "SegmentedControl" should "create a native segmented control with the given segments" in:
    startApp()
    onUi:
      val win = Window.create("Seg Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha", "Beta", "Gamma"), win)
      seg.id should not be 0L
      seg.segments.toList shouldBe List("Alpha", "Beta", "Gamma")
      // A fresh control selects nothing.
      seg.selectedIndex shouldBe -1
      seg.selectedSegment shouldBe empty

  it should "update and read back its segments" in:
    startApp()
    onUi:
      val win = Window.create("Seg Segments Test", 320, 240)
      val seg = SegmentedControl.create(Seq("One"), win)
      seg.setSegments(Seq("X", "Y", "Z"))
      seg.segments.toList shouldBe List("X", "Y", "Z")
      // Replacing the segments invalidates the old selection.
      seg.selectedIndex shouldBe -1

  it should "clear the selection when the segments are replaced" in:
    startApp()
    onUi:
      val win = Window.create("Seg ClearSel Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha", "Beta", "Gamma"), win)
      seg.selectedIndex = 1
      seg.selectedIndex shouldBe 1
      seg.setSegments(Seq("One", "Two"))
      seg.selectedIndex shouldBe -1
      seg.selectedSegment shouldBe empty

  it should "select a segment programmatically and read it back" in:
    startApp()
    onUi:
      val win = Window.create("Seg Select Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha", "Beta", "Gamma"), win)

      seg.selectedIndex = 1
      seg.selectedIndex shouldBe 1
      seg.selectedSegment shouldBe Some("Beta")

      // An out-of-range index is ignored, and a selected control cannot be
      // deselected through the API (the same contract the list box follows).
      seg.selectedIndex = 5
      seg.selectedIndex shouldBe 1
      seg.selectedIndex = -1
      seg.selectedIndex shouldBe 1

  it should "round-trip its value as text" in:
    startApp()
    onUi:
      val win = Window.create("Seg Text Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha", "Beta"), win)

      // Nothing selected: no value.
      seg.text shouldBe ""

      seg.selectedIndex = 1
      seg.text shouldBe "Beta"

      // Writing the text selects the first matching segment, silently.
      seg.text = "Alpha"
      seg.selectedIndex shouldBe 0
      seg.text shouldBe "Alpha"

      // Writing text that matches nothing is ignored.
      seg.text = "no such segment"
      seg.selectedIndex shouldBe 0

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Seg Enabled Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha"), win)
      seg.isEnabled shouldBe true
      seg.setEnabled(false)
      seg.isEnabled shouldBe false
      seg.setEnabled(true)
      seg.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Seg Visible Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha"), win)
      seg.isVisible shouldBe true
      seg.setVisible(false)
      seg.isVisible shouldBe false
      seg.setVisible(true)
      seg.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Seg Bounds Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha"), win, Rectangle(10, 20, 220, 28))

      val b = seg.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 220
      b.height shouldBe 28

      seg.setBounds(Rectangle(30, 40, 240, 32))
      val moved = seg.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 240
      moved.height shouldBe 32

  it should "fire a selection event when the user picks a segment" in:
    startApp()
    onUi:
      val win = Window.create("Seg SelEvent Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha", "Beta", "Gamma"), win)

      var fired = 0
      var seenId = -1L
      var seenIndex = -2
      seg.onSelectionChanged: e =>
        fired += 1
        seenId = e.componentId
        seenIndex = e.selectedIndex

      Ui.simulateSegmentedControlSelect(seg, 1)

      fired shouldBe 1
      seenId shouldBe seg.id
      seenIndex shouldBe 1
      seg.selectedIndex shouldBe 1

  it should "fire a selection event for each new pick" in:
    startApp()
    onUi:
      val win = Window.create("Seg SelEventSeq Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha", "Beta", "Gamma"), win)

      val seen = new AtomicInteger(-2)
      val fired = new AtomicInteger(0)
      seg.onSelectionChanged: e =>
        fired.incrementAndGet()
        seen.set(e.selectedIndex)

      Ui.simulateSegmentedControlSelect(seg, 0)
      fired.get() shouldBe 1
      seen.get() shouldBe 0

      Ui.simulateSegmentedControlSelect(seg, 2)
      fired.get() shouldBe 2
      seen.get() shouldBe 2

  it should "not fire an event when the same segment is picked twice" in:
    startApp()
    onUi:
      val win = Window.create("Seg SelEventDedupe Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha", "Beta", "Gamma"), win)

      val fired = new AtomicInteger(0)
      seg.onSelectionChanged(_ => fired.incrementAndGet())

      Ui.simulateSegmentedControlSelect(seg, 1)
      fired.get() shouldBe 1

      // The native target dedupes a re-pick of the already-selected segment,
      // matching the combo box / list box / radio group's silent re-pick.
      Ui.simulateSegmentedControlSelect(seg, 1)
      fired.get() shouldBe 1

  it should "not fire events when the selection is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Seg Silent Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha", "Beta", "Gamma"), win)

      val fired = new AtomicInteger(0)
      seg.onSelectionChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      seg.selectedIndex = 1
      fired.get() shouldBe 0
      seg.selectedIndex shouldBe 1

      // Neither does writing the text.
      seg.text = "Gamma"
      fired.get() shouldBe 0
      seg.selectedIndex shouldBe 2

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Seg MultiListener Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha", "Beta"), win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      seg.onSelectionChanged(_ => first.incrementAndGet())
      seg.onSelectionChanged(_ => second.incrementAndGet())

      Ui.simulateSegmentedControlSelect(seg, 1)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Seg Off Test", 320, 240)
      val seg = SegmentedControl.create(Seq("Alpha", "Beta"), win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = seg.onSelectionChanged(_ => kept.incrementAndGet())
      val removedSub = seg.onSelectionChanged(_ => removed.incrementAndGet())

      seg.offSelectionChanged(removedSub)

      Ui.simulateSegmentedControlSelect(seg, 1)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      seg.offSelectionChanged(keptSub)
      Ui.simulateSegmentedControlSelect(seg, 0)

      kept.get() shouldBe 1

  it should "not fire an event for a different segmented control" in:
    startApp()
    onUi:
      val win = Window.create("Seg Isolation Test", 320, 320)
      val a = SegmentedControl.create(Seq("A1", "A2"), win, Rectangle(20, 240, 200, 28))
      val b = SegmentedControl.create(Seq("B1", "B2"), win, Rectangle(20, 190, 200, 28))

      val hits = new AtomicInteger(0)
      a.onSelectionChanged(_ => hits.incrementAndGet())

      Ui.simulateSegmentedControlSelect(b, 1)
      hits.get() shouldBe 0

      Ui.simulateSegmentedControlSelect(a, 1)
      hits.get() shouldBe 1

  it should "coexist with a combo box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Seg MixedWidgets Test", 320, 360)
      val seg = SegmentedControl.create(Seq("Tea", "Coffee"), win, Rectangle(20, 280, 200, 28))
      val combo = ComboBox.create(Seq("Milk", "Water"), win, Rectangle(20, 220, 200, 28))
      val label = Label.create("pick a drink", win, Rectangle(20, 190, 200, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 160, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 100, 140, 40))

      seg.onSelectionChanged(e => label.text = s"chose ${seg.segments(e.selectedIndex)}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateSegmentedControlSelect(seg, 1)
      label.text shouldBe "chose Coffee"
      seg.selectedIndex shouldBe 1
      combo.selectedIndex shouldBe -1