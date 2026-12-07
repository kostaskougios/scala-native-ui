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
 * Verifies the JNI-backed date picker against a real AppKit NSDatePicker: the
 * picked instant (epoch millis, which round-trip exactly), the text contract
 * (instant as a string / parse back), enabled, visibility, bounds, and the
 * date-change event (fired for a user pick, silent for a programmatic write).
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class DatePickerSpec extends AnyFlatSpec with Matchers:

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

  // A fixed instant (2025-12-07T10:44:16Z-ish) whose epoch-millis round-trip
  // through NSDate is exact, so the assertions are deterministic.
  private val Instant = 1765123456000L

  "DatePicker" should "create a native date picker" in:
    startApp()
    onUi:
      val win = Window.create("Date Test", 320, 240)
      val picker = DatePicker.create(win)
      picker.id should not be 0L
      picker.isEnabled shouldBe true
      picker.isVisible shouldBe true

  it should "set and read back its date" in:
    startApp()
    onUi:
      val win = Window.create("Date Value Test", 320, 240)
      val picker = DatePicker.create(win)

      picker.dateValue = Instant
      picker.dateValue shouldBe Instant

      // Another instant round-trips too.
      picker.dateValue = Instant + 86400000L
      picker.dateValue shouldBe Instant + 86400000L

  it should "round-trip its date as text" in:
    startApp()
    onUi:
      val win = Window.create("Date Text Test", 320, 240)
      val picker = DatePicker.create(win)

      picker.dateValue = Instant
      picker.text shouldBe Instant.toString

      // Writing the text moves the pick, silently.
      picker.text = (Instant + 1000L).toString
      picker.dateValue shouldBe Instant + 1000L

      // Text that is not a number is ignored.
      picker.text = "not a number"
      picker.dateValue shouldBe Instant + 1000L

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Date Enabled Test", 320, 240)
      val picker = DatePicker.create(win)
      picker.isEnabled shouldBe true
      picker.setEnabled(false)
      picker.isEnabled shouldBe false
      picker.setEnabled(true)
      picker.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Date Visible Test", 320, 240)
      val picker = DatePicker.create(win)
      picker.isVisible shouldBe true
      picker.setVisible(false)
      picker.isVisible shouldBe false
      picker.setVisible(true)
      picker.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Date Bounds Test", 320, 240)
      val picker = DatePicker.create(win, Rectangle(10, 20, 200, 40))

      val b = picker.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 200
      b.height shouldBe 40

      picker.setBounds(Rectangle(30, 40, 220, 48))
      val moved = picker.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 220
      moved.height shouldBe 48

  it should "fire a date-change event when the user picks a date" in:
    startApp()
    onUi:
      val win = Window.create("Date SelEvent Test", 320, 240)
      val picker = DatePicker.create(win)
      picker.dateValue = Instant

      var fired = 0
      var seenId = -1L
      var seenOld = -1L
      var seenNew = -1L
      picker.onValueChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldValue
        seenNew = e.newValue

      Ui.simulateDatePickerChange(picker, Instant + 86400000L)

      fired shouldBe 1
      seenId shouldBe picker.id
      seenOld shouldBe Instant
      seenNew shouldBe Instant + 86400000L
      picker.dateValue shouldBe Instant + 86400000L

  it should "chain old and new values across successive picks" in:
    startApp()
    onUi:
      val win = Window.create("Date Chain Test", 320, 240)
      val picker = DatePicker.create(win)
      picker.dateValue = Instant

      val seen = new java.util.ArrayList[(Long, Long)]()
      picker.onValueChanged: e =>
        seen.add((e.oldValue, e.newValue))

      Ui.simulateDatePickerChange(picker, Instant + 1000L)
      Ui.simulateDatePickerChange(picker, Instant + 2000L)

      seen.size() shouldBe 2
      seen.get(0) shouldBe ((Instant, Instant + 1000L))
      seen.get(1) shouldBe ((Instant + 1000L, Instant + 2000L))

  it should "not fire an event when the date is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Date Silent Test", 320, 240)
      val picker = DatePicker.create(win)

      val fired = new AtomicInteger(0)
      picker.onValueChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      picker.dateValue = Instant
      fired.get() shouldBe 0
      picker.dateValue shouldBe Instant

      // Neither does writing the text.
      picker.text = (Instant + 1000L).toString
      fired.get() shouldBe 0
      picker.dateValue shouldBe Instant + 1000L

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Date MultiListener Test", 320, 240)
      val picker = DatePicker.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      picker.onValueChanged(_ => first.incrementAndGet())
      picker.onValueChanged(_ => second.incrementAndGet())

      Ui.simulateDatePickerChange(picker, Instant + 86400000L)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Date Off Test", 320, 240)
      val picker = DatePicker.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = picker.onValueChanged(_ => kept.incrementAndGet())
      val removedSub = picker.onValueChanged(_ => removed.incrementAndGet())

      picker.offValueChanged(removedSub)

      Ui.simulateDatePickerChange(picker, Instant + 86400000L)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      picker.offValueChanged(keptSub)
      Ui.simulateDatePickerChange(picker, Instant + 172800000L)

      kept.get() shouldBe 1

  it should "not fire an event for a different date picker" in:
    startApp()
    onUi:
      val win = Window.create("Date Isolation Test", 320, 320)
      val a = DatePicker.create(win, Rectangle(20, 240, 200, 40))
      val b = DatePicker.create(win, Rectangle(20, 180, 200, 40))

      val hits = new AtomicInteger(0)
      a.onValueChanged(_ => hits.incrementAndGet())

      Ui.simulateDatePickerChange(b, Instant + 86400000L)
      hits.get() shouldBe 0

      Ui.simulateDatePickerChange(a, Instant + 86400000L)
      hits.get() shouldBe 1

  it should "coexist with a combo box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Date MixedWidgets Test", 320, 360)
      val picker = DatePicker.create(win, Rectangle(20, 280, 200, 40))
      val combo = ComboBox.create(Seq("Milk", "Water"), win, Rectangle(20, 220, 200, 28))
      val label = Label.create("pick a drink", win, Rectangle(20, 190, 200, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 160, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 100, 140, 40))

      picker.dateValue = Instant
      combo.onSelectionChanged(e => label.text = s"chose ${combo.items(e.selectedIndex)}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      // The picker holds its instant while the other widgets stay interactive.
      Ui.simulateComboBoxSelect(combo, 1)
      label.text shouldBe "chose Water"
      picker.dateValue shouldBe Instant