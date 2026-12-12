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
 * Verifies the JNI-backed calendar view against a real AppKit composite: the
 * selected instant (epoch millis), the displayed month, the month navigation,
 * the text contract, enabled, visibility, bounds, and the date-change event
 * (fired for a user pick, silent for a programmatic write and for navigation).
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class CalendarSpec extends AnyFlatSpec with Matchers:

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

  // A fixed instant (2025-12-07-ish) whose epoch-millis round-trip through
  // NSDate is exact, so the assertions are deterministic. Its month (December
  // 2025) is the display's starting point in the navigation tests.
  private val Instant = 1765123456000L

  // The same instant 25 days on: 2026-01-01-ish, in the next month.
  private val NextMonth = Instant + 25 * 86400000L

  "Calendar" should "create a native calendar" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Test", 320, 320)
      val calendar = Calendar.create(win)
      calendar.id should not be 0L
      calendar.isEnabled shouldBe true
      calendar.isVisible shouldBe true
      // A fresh calendar selects the current instant and shows its month.
      calendar.dateValue should be > 0L
      val (year, month) = calendar.displayedMonth
      year should be > 0
      month should (be >= 1 and be <= 12)

  it should "set and read back its selected date" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Value Test", 320, 320)
      val calendar = Calendar.create(win)

      calendar.dateValue = Instant
      calendar.dateValue shouldBe Instant

      // Another instant round-trips too.
      calendar.dateValue = NextMonth
      calendar.dateValue shouldBe NextMonth

  it should "show the month of the selected instant" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Month Test", 320, 320)
      val calendar = Calendar.create(win)

      // Selecting an instant moves the display to its month (silently).
      calendar.dateValue = Instant
      calendar.displayedMonth shouldBe ((2025, 12))

      // A pick in another month moves the display there too.
      calendar.dateValue = NextMonth
      calendar.displayedMonth shouldBe ((2026, 1))

  it should "round-trip its selection as text" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Text Test", 320, 320)
      val calendar = Calendar.create(win)

      calendar.dateValue = Instant
      calendar.text shouldBe Instant.toString

      // Writing the text moves the selection, silently.
      calendar.text = (Instant + 1000L).toString
      calendar.dateValue shouldBe Instant + 1000L

      // Text that is not a number is ignored.
      calendar.text = "not a number"
      calendar.dateValue shouldBe Instant + 1000L

  it should "move the display a month at a time" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Nav Test", 320, 320)
      val calendar = Calendar.create(win)
      calendar.dateValue = Instant   // December 2025

      calendar.showNextMonth()
      calendar.displayedMonth shouldBe ((2026, 1))   // the year rolls over

      calendar.showPreviousMonth()
      calendar.displayedMonth shouldBe ((2025, 12))

      calendar.showPreviousMonth()
      calendar.displayedMonth shouldBe ((2025, 11))

      calendar.showNextMonth()
      calendar.displayedMonth shouldBe ((2025, 12))

      // Navigation does not move the selection.
      calendar.dateValue shouldBe Instant

  it should "fire a date-change event when the user picks a day" in:
    startApp()
    onUi:
      val win = Window.create("Calendar SelEvent Test", 320, 320)
      val calendar = Calendar.create(win)
      calendar.dateValue = Instant

      var fired = 0
      var seenId = -1L
      var seenOld = -1L
      var seenNew = -1L
      calendar.onValueChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldValue
        seenNew = e.newValue

      // Pick a day three days on, in the same month.
      Ui.simulateCalendarSelect(calendar, Instant + 3 * 86400000L)

      fired shouldBe 1
      seenId shouldBe calendar.id
      seenOld shouldBe Instant
      // The pick lands on the clicked day (its local midnight), which the
      // control then holds.
      calendar.dateValue shouldBe seenNew
      seenNew should be > Instant

  it should "move the display to the picked day's month" in:
    startApp()
    onUi:
      val win = Window.create("Calendar CrossMonth Test", 320, 320)
      val calendar = Calendar.create(win)
      calendar.dateValue = Instant   // December 2025

      var fired = 0
      var seenOld = -1L
      var seenNew = -1L
      calendar.onValueChanged: e =>
        fired += 1
        seenOld = e.oldValue
        seenNew = e.newValue

      // A pick in the next month moves the display there, as a user would.
      Ui.simulateCalendarSelect(calendar, NextMonth)

      fired shouldBe 1
      seenOld shouldBe Instant
      calendar.displayedMonth shouldBe ((2026, 1))
      calendar.dateValue shouldBe seenNew

  it should "not fire an event for a programmatic write or navigation" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Silent Test", 320, 320)
      val calendar = Calendar.create(win)

      val fired = new AtomicInteger(0)
      calendar.onValueChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      calendar.dateValue = Instant
      fired.get() shouldBe 0

      // Neither does writing the text.
      calendar.text = (Instant + 1000L).toString
      fired.get() shouldBe 0

      // Neither does moving the display a month.
      calendar.showNextMonth()
      calendar.showPreviousMonth()
      fired.get() shouldBe 0

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Calendar MultiListener Test", 320, 320)
      val calendar = Calendar.create(win)
      calendar.dateValue = Instant

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      calendar.onValueChanged(_ => first.incrementAndGet())
      calendar.onValueChanged(_ => second.incrementAndGet())

      Ui.simulateCalendarSelect(calendar, Instant + 86400000L)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Off Test", 320, 320)
      val calendar = Calendar.create(win)
      calendar.dateValue = Instant

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = calendar.onValueChanged(_ => kept.incrementAndGet())
      val removedSub = calendar.onValueChanged(_ => removed.incrementAndGet())

      calendar.offValueChanged(removedSub)

      Ui.simulateCalendarSelect(calendar, Instant + 86400000L)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      calendar.offValueChanged(keptSub)
      Ui.simulateCalendarSelect(calendar, Instant + 2 * 86400000L)

      kept.get() shouldBe 1

  it should "not fire an event for a different calendar" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Isolation Test", 320, 480)
      val a = Calendar.create(win, Rectangle(20, 240, 220, 220))
      val b = Calendar.create(win, Rectangle(20, 10, 220, 220))

      val hits = new AtomicInteger(0)
      a.onValueChanged(_ => hits.incrementAndGet())

      Ui.simulateCalendarSelect(b, Instant + 86400000L)
      hits.get() shouldBe 0

      Ui.simulateCalendarSelect(a, Instant + 86400000L)
      hits.get() shouldBe 1

  it should "not cross events with a date picker" in:
    startApp()
    onUi:
      // The calendar and the date picker share one native registration table,
      // keyed by handle: each widget's events must stay its own.
      val win = Window.create("Calendar MixedWithPicker Test", 320, 480)
      val calendar = Calendar.create(win, Rectangle(20, 240, 220, 220))
      val picker = DatePicker.create(win, Rectangle(20, 180, 200, 40))
      calendar.dateValue = Instant
      picker.dateValue = Instant

      val calendarHits = new AtomicInteger(0)
      val pickerHits = new AtomicInteger(0)
      calendar.onValueChanged(_ => calendarHits.incrementAndGet())
      picker.onValueChanged(_ => pickerHits.incrementAndGet())

      Ui.simulateDatePickerChange(picker, Instant + 86400000L)
      pickerHits.get() shouldBe 1
      calendarHits.get() shouldBe 0

      Ui.simulateCalendarSelect(calendar, Instant + 86400000L)
      calendarHits.get() shouldBe 1
      pickerHits.get() shouldBe 1

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Enabled Test", 320, 320)
      val calendar = Calendar.create(win)
      calendar.isEnabled shouldBe true
      calendar.setEnabled(false)
      calendar.isEnabled shouldBe false
      calendar.setEnabled(true)
      calendar.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Visible Test", 320, 320)
      val calendar = Calendar.create(win)
      calendar.isVisible shouldBe true
      calendar.setVisible(false)
      calendar.isVisible shouldBe false
      calendar.setVisible(true)
      calendar.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Bounds Test", 320, 320)
      val calendar = Calendar.create(win, Rectangle(10, 20, 220, 220))

      val b = calendar.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 220
      b.height shouldBe 220

      calendar.setBounds(Rectangle(30, 40, 240, 240))
      val moved = calendar.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 240
      moved.height shouldBe 240

  it should "become inert once disposed" in:
    startApp()
    onUi:
      val win = Window.create("Calendar Dispose Test", 320, 320)
      val calendar = Calendar.create(win)
      calendar.dateValue = Instant

      val fired = new AtomicInteger(0)
      calendar.onValueChanged(_ => fired.incrementAndGet())

      calendar.dispose()
      calendar.isDisposed shouldBe true

      // Every entry point is a no-op on a disposed calendar: the handle is
      // zeroed and the registrations are gone, so nothing routes anywhere.
      // (The enabled intent is remembered on the target, which is gone, so a
      // disposed calendar reports itself enabled; the container is gone too,
      // so it reports itself not visible.)
      Ui.simulateCalendarSelect(calendar, Instant + 86400000L)
      fired.get() shouldBe 0
      calendar.dateValue shouldBe 0L
      calendar.displayedMonth shouldBe ((0, 0))
      calendar.showPreviousMonth()
      calendar.showNextMonth()
      calendar.setEnabled(false)
      calendar.isEnabled shouldBe true
      calendar.setVisible(false)
      calendar.isVisible shouldBe false