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
 * Verifies the JNI-backed alert / message box against a real NSAlert: the
 * message and informative text (which round-trip exactly), the message-as-text
 * contract, the fixed button row (reported in the order the buttons were
 * added), the stored visibility / bounds round-trip, the neutral accessibility
 * hooks, and the button event (fired for a click, silent for a programmatic
 * write).
 *
 * The alert's modal session is driven by the user and cannot be exercised
 * headlessly; the button event is driven through the same dispatcher the real
 * click reaches, so registration and dispatch are genuinely exercised. Written
 * against the OS-neutral `osui.ui` API, and pinned onto one dedicated UI
 * thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class AlertSpec extends AnyFlatSpec with Matchers:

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

  "Alert" should "create a native alert" in:
    startApp()
    onUi:
      val alert = Alert.create("Save changes?", Seq("Save", "Discard", "Cancel"))
      alert.id should not be 0L
      alert.message shouldBe "Save changes?"
      alert.text shouldBe "Save changes?"
      alert.informativeText shouldBe ""
      alert.buttons.toList shouldBe List("Save", "Discard", "Cancel")
      alert.isEnabled shouldBe true
      // A message box is placed by the toolkit and shown by exec, so its
      // visibility and bounds are stored values that round-trip.
      alert.isVisible shouldBe false
      alert.bounds.width shouldBe 0

  it should "require at least one button" in:
    // An alert with no buttons could never be dismissed; the factory refuses
    // it before any native work happens.
    an [IllegalArgumentException] should be thrownBy
      Alert.create("Hi", Seq.empty[String])

  it should "set and read back its message" in:
    startApp()
    onUi:
      val alert = Alert.create("Before", Seq("OK"))
      alert.message = "After"
      alert.message shouldBe "After"
      // `text` is the same value as the message on an alert.
      alert.text shouldBe "After"
      // Writing the text replaces the message.
      alert.text = "Via text"
      alert.message shouldBe "Via text"

  it should "set and read back its informative text" in:
    startApp()
    onUi:
      val alert = Alert.create("Title", Seq("OK"), informativeText = "More info")
      alert.informativeText shouldBe "More info"
      alert.informativeText = "Even more"
      alert.informativeText shouldBe "Even more"
      alert.informativeText = ""
      alert.informativeText shouldBe ""

  it should "report its buttons in the order they were added" in:
    startApp()
    onUi:
      val single = Alert.create("One", Seq("Only"))
      single.buttons.toList shouldBe List("Only")

      val many = Alert.create("Many", Seq("First", "Second", "Third"))
      many.buttons.toList shouldBe List("First", "Second", "Third")

  it should "round-trip its stored visibility and bounds" in:
    startApp()
    onUi:
      val alert = Alert.create("Stored", Seq("OK"))
      alert.setVisible(true)
      alert.isVisible shouldBe true
      alert.setVisible(false)
      alert.isVisible shouldBe false

      alert.setBounds(Rectangle(10, 20, 300, 120))
      alert.bounds.x shouldBe 10
      alert.bounds.y shouldBe 20
      alert.bounds.width shouldBe 300
      alert.bounds.height shouldBe 120

  it should "report neutral accessibility" in:
    startApp()
    onUi:
      // NSAlert carries no accessibility label / role of its own, so the
      // generic hooks are a safe no-op: an empty label, an "AXUnknown" role.
      val alert = Alert.create("A11y", Seq("OK"))
      alert.accessibilityLabel shouldBe ""
      alert.accessibilityRole shouldBe "AXUnknown"
      alert.accessibilityLabel = "ignored"
      alert.accessibilityRole = "AXButton"
      alert.accessibilityLabel shouldBe ""
      alert.accessibilityRole shouldBe "AXUnknown"

  it should "fire a button event when a button is clicked" in:
    startApp()
    onUi:
      val alert = Alert.create("Click", Seq("Save", "Discard", "Cancel"))

      var fired = 0
      var seenId = -1L
      var seenIndex = -1
      alert.onButton: e =>
        fired += 1
        seenId = e.componentId
        seenIndex = e.buttonIndex

      Ui.simulateAlertButton(alert, 1)

      fired shouldBe 1
      seenId shouldBe alert.id
      seenIndex shouldBe 1

  it should "stay silent when the alert is written to" in:
    startApp()
    onUi:
      val alert = Alert.create("Silent", Seq("OK"))

      val fired = new AtomicInteger(0)
      alert.onButton(_ => fired.incrementAndGet())

      // Programmatic writes are not clicks and must stay silent.
      alert.message = "Renamed"
      alert.informativeText = "Sub-line"
      fired.get() shouldBe 0

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val alert = Alert.create("MultiListener", Seq("OK"))

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      alert.onButton(_ => first.incrementAndGet())
      alert.onButton(_ => second.incrementAndGet())

      Ui.simulateAlertButton(alert, 0)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val alert = Alert.create("Off", Seq("OK"))

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = alert.onButton(_ => kept.incrementAndGet())
      val removedSub = alert.onButton(_ => removed.incrementAndGet())

      alert.offButton(removedSub)

      Ui.simulateAlertButton(alert, 0)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      alert.offButton(keptSub)
      Ui.simulateAlertButton(alert, 0)

      kept.get() shouldBe 1

  it should "not fire an event for a different alert" in:
    startApp()
    onUi:
      val a = Alert.create("Isolation A", Seq("OK"))
      val b = Alert.create("Isolation B", Seq("OK"))

      val hits = new AtomicInteger(0)
      a.onButton(_ => hits.incrementAndGet())

      Ui.simulateAlertButton(b, 0)
      hits.get() shouldBe 0

      Ui.simulateAlertButton(a, 1)
      hits.get() shouldBe 1