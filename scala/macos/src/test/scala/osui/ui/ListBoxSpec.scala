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
 * Verifies the JNI-backed list box against a real AppKit single-column
 * NSTableView: items, the selected index (read straight off the table), the
 * text contract (selected item / first-match write), enabled/visibility,
 * bounds, and the selection-change event (fired for a user pick, silent for a
 * programmatic write).
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class ListBoxSpec extends AnyFlatSpec with Matchers:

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

  "ListBox" should "create a native list box with the given items" in:
    startApp()
    onUi:
      val win = Window.create("List Test", 320, 240)
      val list = ListBox.create(Seq("Alpha", "Beta", "Gamma"), win)
      list.id should not be 0L
      list.items.toList shouldBe List("Alpha", "Beta", "Gamma")
      list.selectedIndex shouldBe -1
      list.selectedItem shouldBe empty

  it should "update and read back its items" in:
    startApp()
    onUi:
      val win = Window.create("List Items Test", 320, 240)
      val list = ListBox.create(Seq("One"), win)
      list.setItems(Seq("X", "Y", "Z"))
      list.items.toList shouldBe List("X", "Y", "Z")
      // Replacing the list invalidates the old selection.
      list.selectedIndex shouldBe -1

  it should "clear the selection when the list is replaced" in:
    startApp()
    onUi:
      val win = Window.create("List ClearSel Test", 320, 240)
      val list = ListBox.create(Seq("Alpha", "Beta", "Gamma"), win)
      list.selectedIndex = 1
      list.selectedIndex shouldBe 1
      list.setItems(Seq("One", "Two"))
      list.selectedIndex shouldBe -1
      list.selectedItem shouldBe empty

  it should "select an item programmatically and read it back" in:
    startApp()
    onUi:
      val win = Window.create("List Select Test", 320, 240)
      val list = ListBox.create(Seq("Alpha", "Beta", "Gamma"), win)

      list.selectedIndex = 1
      list.selectedIndex shouldBe 1
      list.selectedItem shouldBe Some("Beta")

      // An out-of-range index is ignored, and a list box cannot be deselected.
      list.selectedIndex = 5
      list.selectedIndex shouldBe 1
      list.selectedIndex = -1
      list.selectedIndex shouldBe 1

  it should "round-trip its value as text" in:
    startApp()
    onUi:
      val win = Window.create("List Text Test", 320, 240)
      val list = ListBox.create(Seq("Alpha", "Beta"), win)

      // Nothing selected: no value.
      list.text shouldBe ""

      list.selectedIndex = 1
      list.text shouldBe "Beta"

      // Writing the text selects the first matching item, silently.
      list.text = "Alpha"
      list.selectedIndex shouldBe 0
      list.text shouldBe "Alpha"

      // Writing text that matches nothing is ignored.
      list.text = "no such item"
      list.selectedIndex shouldBe 0

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("List Enabled Test", 320, 240)
      val list = ListBox.create(Seq("Alpha"), win)
      list.isEnabled shouldBe true
      list.setEnabled(false)
      list.isEnabled shouldBe false
      list.setEnabled(true)
      list.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("List Visible Test", 320, 240)
      val list = ListBox.create(Seq("Alpha"), win)
      list.isVisible shouldBe true
      list.setVisible(false)
      list.isVisible shouldBe false
      list.setVisible(true)
      list.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("List Bounds Test", 320, 240)
      val list = ListBox.create(Seq("Alpha"), win, Rectangle(10, 20, 220, 120))

      val b = list.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 220
      b.height shouldBe 120

      list.setBounds(Rectangle(30, 40, 240, 140))
      val moved = list.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 240
      moved.height shouldBe 140

  it should "fire a selection event when the user picks an item" in:
    startApp()
    onUi:
      val win = Window.create("List SelEvent Test", 320, 240)
      val list = ListBox.create(Seq("Alpha", "Beta", "Gamma"), win)

      var fired = 0
      var seenId = -1L
      var seenIndex = -2
      list.onSelectionChanged: e =>
        fired += 1
        seenId = e.componentId
        seenIndex = e.selectedIndex

      Ui.simulateListBoxSelect(list, 1)

      fired shouldBe 1
      seenId shouldBe list.id
      seenIndex shouldBe 1
      list.selectedIndex shouldBe 1

  it should "fire a selection event for each new pick" in:
    startApp()
    onUi:
      val win = Window.create("List SelEventSeq Test", 320, 240)
      val list = ListBox.create(Seq("Alpha", "Beta", "Gamma"), win)

      val seen = new AtomicInteger(-2)
      val fired = new AtomicInteger(0)
      list.onSelectionChanged: e =>
        fired.incrementAndGet()
        seen.set(e.selectedIndex)

      Ui.simulateListBoxSelect(list, 0)
      fired.get() shouldBe 1
      seen.get() shouldBe 0

      Ui.simulateListBoxSelect(list, 2)
      fired.get() shouldBe 2
      seen.get() shouldBe 2

  it should "not fire an event when the same item is picked twice" in:
    startApp()
    onUi:
      val win = Window.create("List SelEventDedupe Test", 320, 240)
      val list = ListBox.create(Seq("Alpha", "Beta", "Gamma"), win)

      val fired = new AtomicInteger(0)
      list.onSelectionChanged(_ => fired.incrementAndGet())

      Ui.simulateListBoxSelect(list, 1)
      fired.get() shouldBe 1

      // AppKit does not report a re-pick of the already-selected row.
      Ui.simulateListBoxSelect(list, 1)
      fired.get() shouldBe 1

  it should "not fire events when the selection is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("List Silent Test", 320, 240)
      val list = ListBox.create(Seq("Alpha", "Beta", "Gamma"), win)

      val fired = new AtomicInteger(0)
      list.onSelectionChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      list.selectedIndex = 1
      fired.get() shouldBe 0
      list.selectedIndex shouldBe 1

      // Neither does writing the text.
      list.text = "Gamma"
      fired.get() shouldBe 0
      list.selectedIndex shouldBe 2

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("List MultiListener Test", 320, 240)
      val list = ListBox.create(Seq("Alpha", "Beta"), win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      list.onSelectionChanged(_ => first.incrementAndGet())
      list.onSelectionChanged(_ => second.incrementAndGet())

      Ui.simulateListBoxSelect(list, 1)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("List Off Test", 320, 240)
      val list = ListBox.create(Seq("Alpha", "Beta"), win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = list.onSelectionChanged(_ => kept.incrementAndGet())
      val removedSub = list.onSelectionChanged(_ => removed.incrementAndGet())

      list.offSelectionChanged(removedSub)

      Ui.simulateListBoxSelect(list, 1)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      list.offSelectionChanged(keptSub)
      Ui.simulateListBoxSelect(list, 0)

      kept.get() shouldBe 1

  it should "not fire an event for a different list box" in:
    startApp()
    onUi:
      val win = Window.create("List Isolation Test", 320, 320)
      val a = ListBox.create(Seq("A1", "A2"), win, Rectangle(20, 200, 200, 100))
      val b = ListBox.create(Seq("B1", "B2"), win, Rectangle(20, 80, 200, 100))

      val hits = new AtomicInteger(0)
      a.onSelectionChanged(_ => hits.incrementAndGet())

      Ui.simulateListBoxSelect(b, 1)
      hits.get() shouldBe 0

      Ui.simulateListBoxSelect(a, 1)
      hits.get() shouldBe 1

  it should "coexist with a combo box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("List MixedWidgets Test", 320, 360)
      val list = ListBox.create(Seq("Tea", "Coffee"), win, Rectangle(20, 240, 200, 100))
      val combo = ComboBox.create(Seq("Milk", "Water"), win, Rectangle(20, 180, 200, 28))
      val label = Label.create("pick a drink", win, Rectangle(20, 150, 200, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 120, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 60, 140, 40))

      list.onSelectionChanged(e => label.text = s"chose ${list.items(e.selectedIndex)}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateListBoxSelect(list, 1)
      label.text shouldBe "chose Coffee"
      list.selectedIndex shouldBe 1
      combo.selectedIndex shouldBe -1