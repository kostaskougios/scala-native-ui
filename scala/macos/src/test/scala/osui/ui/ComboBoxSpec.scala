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
 * Verifies the JNI-backed combo box against a real AppKit `NSComboBox`: items,
 * the natively-tracked selected index, editability, enabled/visibility, bounds,
 * the current value, and the selection-change event (fired for a user pick,
 * silent for a programmatic write).
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class ComboBoxSpec extends AnyFlatSpec with Matchers:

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
    // Bounded so a wedged native call fails the test quickly instead of
    // hanging the suite; the tasks themselves finish in milliseconds.
    if !latch.await(10, TimeUnit.SECONDS) then
      throw new AssertionError("Timed out waiting for UI thread task")
    val e = error.get()
    if e != null then throw new RuntimeException(e)
    result.get().asInstanceOf[T]

  /** Boots the shared NSApplication exactly once per JVM. */
  private def startApp(): Long = onUi(Ui.start())

  "ComboBox" should "create a native combo box with the given items" in:
    startApp()
    onUi:
      val win = Window.create("Combo Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha", "Beta", "Gamma"), win)
      combo.id should not be 0L
      combo.items.toList shouldBe List("Alpha", "Beta", "Gamma")
      combo.selectedIndex shouldBe -1
      combo.selectedItem shouldBe empty

  it should "create a read-only drop-down by default" in:
    startApp()
    onUi:
      val win = Window.create("Combo ReadOnly Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha"), win)
      combo.isEditable shouldBe false

  it should "create an editable combo box when asked" in:
    startApp()
    onUi:
      val win = Window.create("Combo Editable Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha"), win, editable = true)
      combo.isEditable shouldBe true

  it should "update and read back its items" in:
    startApp()
    onUi:
      val win = Window.create("Combo Items Test", 320, 200)
      val combo = ComboBox.create(Seq("One"), win)
      combo.setItems(Seq("X", "Y", "Z"))
      combo.items.toList shouldBe List("X", "Y", "Z")
      // Replacing the list invalidates the old selection.
      combo.selectedIndex shouldBe -1

  it should "select an item programmatically and read it back" in:
    startApp()
    onUi:
      val win = Window.create("Combo Select Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha", "Beta", "Gamma"), win)

      combo.selectedIndex = 1
      combo.selectedIndex shouldBe 1
      combo.selectedItem shouldBe Some("Beta")

      // An out-of-range index is ignored, and a combo box cannot be deselected.
      combo.selectedIndex = 5
      combo.selectedIndex shouldBe 1
      combo.selectedIndex = -1
      combo.selectedIndex shouldBe 1

  it should "toggle its editable state" in:
    startApp()
    onUi:
      val win = Window.create("Combo EditableToggle Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha"), win)
      combo.isEditable shouldBe false
      combo.setEditable(true)
      combo.isEditable shouldBe true
      combo.setEditable(false)
      combo.isEditable shouldBe false

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Combo Enabled Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha"), win)
      combo.isEnabled shouldBe true
      combo.setEnabled(false)
      combo.isEnabled shouldBe false
      combo.setEnabled(true)
      combo.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Combo Visible Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha"), win)
      combo.isVisible shouldBe true
      combo.setVisible(false)
      combo.isVisible shouldBe false
      combo.setVisible(true)
      combo.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Combo Bounds Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha"), win, Rectangle(10, 20, 220, 28))

      val b = combo.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 220
      b.height shouldBe 28

      combo.setBounds(Rectangle(30, 40, 240, 32))
      val moved = combo.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 240
      moved.height shouldBe 32

  it should "round-trip its current value as text" in:
    startApp()
    onUi:
      val win = Window.create("Combo Text Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha", "Beta"), win)
      combo.selectedIndex = 1
      combo.text shouldBe "Beta"
      combo.text = "typed value"
      combo.text shouldBe "typed value"

  it should "fire a selection event when the user picks an item" in:
    startApp()
    onUi:
      val win = Window.create("Combo SelEvent Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha", "Beta", "Gamma"), win)

      var fired = 0
      var seenId = -1L
      var seenIndex = -2
      combo.onSelectionChanged: e =>
        fired += 1
        seenId = e.componentId
        seenIndex = e.selectedIndex

      Ui.simulateComboBoxSelect(combo, 1)

      fired shouldBe 1
      seenId shouldBe combo.id
      seenIndex shouldBe 1
      combo.selectedIndex shouldBe 1

  it should "fire a selection event for each new pick" in:
    startApp()
    onUi:
      val win = Window.create("Combo SelEventSeq Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha", "Beta", "Gamma"), win)

      val seen = new AtomicInteger(-2)
      val fired = new AtomicInteger(0)
      combo.onSelectionChanged: e =>
        fired.incrementAndGet()
        seen.set(e.selectedIndex)

      Ui.simulateComboBoxSelect(combo, 0)
      fired.get() shouldBe 1
      seen.get() shouldBe 0

      Ui.simulateComboBoxSelect(combo, 2)
      fired.get() shouldBe 2
      seen.get() shouldBe 2

  it should "not fire events when the selection is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Combo Silent Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha", "Beta", "Gamma"), win)

      val fired = new AtomicInteger(0)
      combo.onSelectionChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      combo.selectedIndex = 1
      fired.get() shouldBe 0
      combo.selectedIndex shouldBe 1

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Combo MultiListener Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha", "Beta"), win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      combo.onSelectionChanged(_ => first.incrementAndGet())
      combo.onSelectionChanged(_ => second.incrementAndGet())

      Ui.simulateComboBoxSelect(combo, 1)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Combo Off Test", 320, 200)
      val combo = ComboBox.create(Seq("Alpha", "Beta"), win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = combo.onSelectionChanged(_ => kept.incrementAndGet())
      val removedSub = combo.onSelectionChanged(_ => removed.incrementAndGet())

      combo.offSelectionChanged(removedSub)

      Ui.simulateComboBoxSelect(combo, 1)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      combo.offSelectionChanged(keptSub)
      Ui.simulateComboBoxSelect(combo, 0)

      kept.get() shouldBe 1

  it should "not fire an event for a different combo box" in:
    startApp()
    onUi:
      val win = Window.create("Combo Isolation Test", 320, 200)
      val a = ComboBox.create(Seq("A1", "A2"), win, Rectangle(20, 120, 200, 28))
      val b = ComboBox.create(Seq("B1", "B2"), win, Rectangle(20, 80, 200, 28))

      val hits = new AtomicInteger(0)
      a.onSelectionChanged(_ => hits.incrementAndGet())

      Ui.simulateComboBoxSelect(b, 1)
      hits.get() shouldBe 0

      Ui.simulateComboBoxSelect(a, 1)
      hits.get() shouldBe 1

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Combo MixedWidgets Test", 320, 300)
      val combo = ComboBox.create(Seq("Tea", "Coffee"), win, Rectangle(20, 220, 200, 28))
      val label = Label.create("pick a drink", win, Rectangle(20, 190, 200, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 150, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 100, 140, 40))

      combo.onSelectionChanged(e => label.text = s"chose ${combo.items(e.selectedIndex)}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateComboBoxSelect(combo, 1)
      label.text shouldBe "chose Coffee"
      combo.selectedIndex shouldBe 1