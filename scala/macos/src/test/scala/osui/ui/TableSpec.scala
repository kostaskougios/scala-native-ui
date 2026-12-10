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
 * Verifies the JNI-backed table against a real AppKit multi-column
 * NSTableView: the column headers and the row grid (round-trips, replacement
 * semantics, ragged rows), the selected row (read straight off the table),
 * the text contract (selected row joined with " | " / first-match write),
 * enabled/visibility, bounds, and the selection-change event (fired for a user
 * pick, silent for a programmatic write, isolated from every other selection
 * widget in the window).
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class TableSpec extends AnyFlatSpec with Matchers:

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

  private val Cities = Seq(Seq("Athens", "3,706,991"), Seq("Berlin", "3,644,826"),
    Seq("Chios", "43,818"))

  "Table" should "create a native table with the given columns and rows" in:
    startApp()
    onUi:
      val win = Window.create("Table Test", 340, 280)
      val table = Table.create(Seq("City", "Population"), Cities, win)
      table.id should not be 0L
      table.columns.toList shouldBe List("City", "Population")
      table.rows.toList shouldBe List(Seq("Athens", "3,706,991"),
        Seq("Berlin", "3,644,826"), Seq("Chios", "43,818"))
      table.selectedIndex shouldBe -1
      table.selectedRow shouldBe empty

  it should "replace its headers and keep the selection" in:
    startApp()
    onUi:
      val win = Window.create("Table Columns Test", 340, 280)
      val table = Table.create(Seq("City", "Population"), Cities, win)
      table.selectedIndex = 1
      // Replacing the headers does not replace the grid, so the selected row
      // stays; the new titles round-trip.
      table.setColumns(Seq("Name", "Inhabitants", "Area"))
      table.columns.toList shouldBe List("Name", "Inhabitants", "Area")
      table.selectedIndex shouldBe 1
      table.rows.size shouldBe 3

  it should "replace its grid and clear the selection" in:
    startApp()
    onUi:
      val win = Window.create("Table Rows Test", 340, 280)
      val table = Table.create(Seq("City", "Population"), Cities, win)
      table.selectedIndex = 1
      table.selectedIndex shouldBe 1
      table.setRows(Seq(Seq("Rhodes", "53,086")))
      table.rows.toList shouldBe List(Seq("Rhodes", "53,086"))
      // A replaced grid starts with nothing selected.
      table.selectedIndex shouldBe -1
      table.selectedRow shouldBe empty

  it should "round-trip ragged rows as stored" in:
    startApp()
    onUi:
      val win = Window.create("Table Ragged Test", 340, 280)
      val table = Table.create(Seq("A", "B", "C"), Seq.empty, win)
      val ragged = Seq(Seq("one"), Seq("two", "three", "four"), Seq())
      table.setRows(ragged)
      table.rows.toList shouldBe ragged.toList
      // A missing cell renders blank; the model keeps exactly what was set.
      table.selectedIndex = 1
      table.selectedRow shouldBe Some(Seq("two", "three", "four"))

  it should "select a row programmatically and read it back" in:
    startApp()
    onUi:
      val win = Window.create("Table Select Test", 340, 280)
      val table = Table.create(Seq("City", "Population"), Cities, win)

      table.selectedIndex = 1
      table.selectedIndex shouldBe 1
      table.selectedRow shouldBe Some(Seq("Berlin", "3,644,826"))

      // An out-of-range index is ignored, and a table cannot be deselected.
      table.selectedIndex = 5
      table.selectedIndex shouldBe 1
      table.selectedIndex = -1
      table.selectedIndex shouldBe 1

  it should "round-trip its value as text" in:
    startApp()
    onUi:
      val win = Window.create("Table Text Test", 340, 280)
      val table = Table.create(Seq("City", "Population"), Cities, win)

      // Nothing selected: no value.
      table.text shouldBe ""

      table.selectedIndex = 1
      table.text shouldBe "Berlin | 3,644,826"

      // Writing the text selects the first matching row, silently.
      table.text = "Athens | 3,706,991"
      table.selectedIndex shouldBe 0
      table.text shouldBe "Athens | 3,706,991"

      // Writing text that matches nothing is ignored.
      table.text = "no such row"
      table.selectedIndex shouldBe 0

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Table Enabled Test", 340, 280)
      val table = Table.create(Seq("City"), Cities, win)
      table.isEnabled shouldBe true
      table.setEnabled(false)
      table.isEnabled shouldBe false
      table.setEnabled(true)
      table.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Table Visible Test", 340, 280)
      val table = Table.create(Seq("City"), Cities, win)
      table.isVisible shouldBe true
      table.setVisible(false)
      table.isVisible shouldBe false
      table.setVisible(true)
      table.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Table Bounds Test", 340, 280)
      val table = Table.create(Seq("City"), Cities, win, Rectangle(10, 20, 240, 140))

      val b = table.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 240
      b.height shouldBe 140

      table.setBounds(Rectangle(30, 40, 260, 160))
      val moved = table.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 260
      moved.height shouldBe 160

  it should "fire a selection event when the user picks a row" in:
    startApp()
    onUi:
      val win = Window.create("Table SelEvent Test", 340, 280)
      val table = Table.create(Seq("City", "Population"), Cities, win)

      var fired = 0
      var seenId = -1L
      var seenIndex = -2
      table.onSelectionChanged: e =>
        fired += 1
        seenId = e.componentId
        seenIndex = e.selectedIndex

      Ui.simulateTableSelect(table, 1)

      fired shouldBe 1
      seenId shouldBe table.id
      seenIndex shouldBe 1
      table.selectedIndex shouldBe 1

  it should "fire a selection event for each new pick" in:
    startApp()
    onUi:
      val win = Window.create("Table SelEventSeq Test", 340, 280)
      val table = Table.create(Seq("City", "Population"), Cities, win)

      val seen = new AtomicInteger(-2)
      val fired = new AtomicInteger(0)
      table.onSelectionChanged: e =>
        fired.incrementAndGet()
        seen.set(e.selectedIndex)

      Ui.simulateTableSelect(table, 0)
      fired.get() shouldBe 1
      seen.get() shouldBe 0

      Ui.simulateTableSelect(table, 2)
      fired.get() shouldBe 2
      seen.get() shouldBe 2

  it should "not fire an event when the same row is picked twice" in:
    startApp()
    onUi:
      val win = Window.create("Table SelEventDedupe Test", 340, 280)
      val table = Table.create(Seq("City", "Population"), Cities, win)

      val fired = new AtomicInteger(0)
      table.onSelectionChanged(_ => fired.incrementAndGet())

      Ui.simulateTableSelect(table, 1)
      fired.get() shouldBe 1

      // AppKit does not report a re-pick of the already-selected row.
      Ui.simulateTableSelect(table, 1)
      fired.get() shouldBe 1

  it should "not fire events when the selection is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Table Silent Test", 340, 280)
      val table = Table.create(Seq("City", "Population"), Cities, win)

      val fired = new AtomicInteger(0)
      table.onSelectionChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      table.selectedIndex = 1
      fired.get() shouldBe 0
      table.selectedIndex shouldBe 1

      // Neither does writing the text.
      table.text = "Chios | 43,818"
      fired.get() shouldBe 0
      table.selectedIndex shouldBe 2

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Table MultiListener Test", 340, 280)
      val table = Table.create(Seq("City"), Cities, win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      table.onSelectionChanged(_ => first.incrementAndGet())
      table.onSelectionChanged(_ => second.incrementAndGet())

      Ui.simulateTableSelect(table, 1)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Table Off Test", 340, 280)
      val table = Table.create(Seq("City"), Cities, win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = table.onSelectionChanged(_ => kept.incrementAndGet())
      val removedSub = table.onSelectionChanged(_ => removed.incrementAndGet())

      table.offSelectionChanged(removedSub)

      Ui.simulateTableSelect(table, 1)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      table.offSelectionChanged(keptSub)
      Ui.simulateTableSelect(table, 0)

      kept.get() shouldBe 1

  it should "not fire an event for a different table" in:
    startApp()
    onUi:
      val win = Window.create("Table Isolation Test", 340, 340)
      val a = Table.create(Seq("A"), Cities, win, Rectangle(20, 180, 240, 120))
      val b = Table.create(Seq("B"), Cities, win, Rectangle(20, 40, 240, 120))

      val hits = new AtomicInteger(0)
      a.onSelectionChanged(_ => hits.incrementAndGet())

      Ui.simulateTableSelect(b, 1)
      hits.get() shouldBe 0

      Ui.simulateTableSelect(a, 1)
      hits.get() shouldBe 1

  it should "not share events with a list box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Table VsList Test", 340, 340)
      val table = Table.create(Seq("City"), Cities, win, Rectangle(20, 180, 240, 120))
      val list = ListBox.create(Seq("Alpha", "Beta"), win, Rectangle(20, 40, 240, 120))

      val tableHits = new AtomicInteger(0)
      val listHits = new AtomicInteger(0)
      table.onSelectionChanged(_ => tableHits.incrementAndGet())
      list.onSelectionChanged(_ => listHits.incrementAndGet())

      // The table and the list box share the selection dispatch but keep
      // their events separate by native handle.
      Ui.simulateListBoxSelect(list, 1)
      tableHits.get() shouldBe 0
      listHits.get() shouldBe 1

      Ui.simulateTableSelect(table, 1)
      tableHits.get() shouldBe 1
      listHits.get() shouldBe 1

  it should "coexist with a list box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Table MixedWidgets Test", 340, 400)
      val table = Table.create(Seq("City"), Cities, win, Rectangle(20, 280, 240, 100))
      val list = ListBox.create(Seq("Tea", "Coffee"), win, Rectangle(20, 160, 240, 100))
      val label = Label.create("pick a row", win, Rectangle(20, 130, 240, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 100, 240, 24))
      val button = Button.create("Go", win, Rectangle(20, 40, 140, 40))

      table.onSelectionChanged(e => label.text = s"chose ${table.rows(e.selectedIndex).head}")
      list.onSelectionChanged(_ => ())
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateTableSelect(table, 1)
      label.text shouldBe "chose Berlin"
      table.selectedIndex shouldBe 1