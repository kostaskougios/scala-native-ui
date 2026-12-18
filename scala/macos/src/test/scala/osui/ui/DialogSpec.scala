package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.BeforeAndAfterEach
import org.scalatest.matchers.should.Matchers
import osui.common.Point
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed dialog window against a real AppKit window: the
 * title (which round-trips exactly and doubles as text), modeless open,
 * visibility, bounds (the content area, which round-trips exactly), the
 * accessibility hooks, and the dismiss event (fired for a dismissal, silent
 * for a programmatic write).
 *
 * The modal session itself blocks the thread that enters it and is driven by
 * a dismissal from elsewhere, so it cannot be exercised headlessly; the
 * dismiss event is driven through the same target method the real dismissal
 * reaches — both `dismiss` itself and the simulate helper — so registration
 * and dispatch are genuinely exercised. Written against the OS-neutral
 * `osui.ui` API, and pinned onto one dedicated UI thread because AppKit is not
 * thread-safe; throwables are rethrown on the test thread so failures are
 * never silently swallowed.
 */
class DialogSpec extends AnyFlatSpec with Matchers with BeforeAndAfterEach:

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

  "Dialog" should "create a native dialog" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Settings", 320, 200)
      dialog.id should not be 0L
      dialog.title shouldBe "Settings"
      dialog.text shouldBe "Settings"
      dialog.isEnabled shouldBe true
      // A freshly created dialog is not on screen yet.
      dialog.isVisible shouldBe false

  it should "set and read back its title" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Before", 320, 200)
      dialog.title = "After"
      dialog.title shouldBe "After"
      // `text` is the same value as the title on a dialog.
      dialog.text shouldBe "After"
      // Writing the text renames the dialog.
      dialog.text = "Via text"
      dialog.title shouldBe "Via text"

  it should "create a dialog at the requested position" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Placed", 320, 200, at = Point(120, 90))
      val b = dialog.bounds
      b.x shouldBe 120
      b.y shouldBe 90
      b.width shouldBe 320
      b.height shouldBe 200

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Bounds", 300, 200, at = Point(50, 60))

      dialog.setBounds(Rectangle(80, 90, 340, 240))
      val moved = dialog.bounds
      moved.x shouldBe 80
      moved.y shouldBe 90
      moved.width shouldBe 340
      moved.height shouldBe 240

  it should "open modeless and stay where it was placed" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Modeless", 320, 200, at = Point(140, 110))
      dialog.open()
      dialog.isVisible shouldBe true
      // Opening must not move the dialog: its position is the geometry it was
      // created with.
      val b = dialog.bounds
      b.x shouldBe 140
      b.y shouldBe 110
      b.width shouldBe 320
      b.height shouldBe 200

  it should "dispose modeless dialogs during test cleanup" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Cleanup", 320, 200)
      dialog.open()

      Dialog.closeAllForTests()

      dialog.isDisposed shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Visible", 320, 200)
      dialog.isVisible shouldBe false
      dialog.setVisible(true)
      dialog.isVisible shouldBe true
      dialog.setVisible(false)
      dialog.isVisible shouldBe false

  it should "fire a dismiss event when the dialog is dismissed" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Dismiss", 320, 200)

      var fired = 0
      var seenId = -1L
      var seenCode = -1
      dialog.onDismiss: e =>
        fired += 1
        seenId = e.componentId
        seenCode = e.code

      dialog.dismiss(3)

      fired shouldBe 1
      seenId shouldBe dialog.id
      seenCode shouldBe 3

  it should "fire a dismiss event through the simulate helper" in:
    startApp()
    onUi:
      val dialog = Dialog.create("SimDismiss", 320, 200)

      var fired = 0
      var seenCode = -1
      dialog.onDismiss: e =>
        fired += 1
        seenCode = e.code

      Ui.simulateDialogDismiss(dialog, 7)

      fired shouldBe 1
      seenCode shouldBe 7

  it should "stay silent when the dialog is written to" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Silent", 320, 200)

      val fired = new AtomicInteger(0)
      dialog.onDismiss(_ => fired.incrementAndGet())

      // Programmatic writes are not dismissals and must stay silent.
      dialog.title = "Renamed"
      dialog.setBounds(Rectangle(10, 20, 300, 200))
      dialog.setVisible(false)
      dialog.setVisible(true)
      fired.get() shouldBe 0

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val dialog = Dialog.create("MultiListener", 320, 200)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      dialog.onDismiss(_ => first.incrementAndGet())
      dialog.onDismiss(_ => second.incrementAndGet())

      dialog.dismiss(1)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Off", 320, 200)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = dialog.onDismiss(_ => kept.incrementAndGet())
      val removedSub = dialog.onDismiss(_ => removed.incrementAndGet())

      dialog.offDismiss(removedSub)

      dialog.dismiss(1)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      dialog.offDismiss(keptSub)
      dialog.dismiss(2)

      kept.get() shouldBe 1

  it should "not fire an event for a different dialog" in:
    startApp()
    onUi:
      val a = Dialog.create("Isolation A", 320, 200)
      val b = Dialog.create("Isolation B", 320, 200)

      val hits = new AtomicInteger(0)
      a.onDismiss(_ => hits.incrementAndGet())

      Ui.simulateDialogDismiss(b, 1)
      hits.get() shouldBe 0

      Ui.simulateDialogDismiss(a, 2)
      hits.get() shouldBe 1

  it should "round-trip an accessibility label and role" in:
    startApp()
    onUi:
      val dialog = Dialog.create("A11y", 320, 200)
      dialog.accessibilityLabel = "Settings dialog"
      dialog.accessibilityRole = "AXDialog"
      dialog.accessibilityLabel shouldBe "Settings dialog"
      dialog.accessibilityRole shouldBe "AXDialog"

  it should "host a control parented into it" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Commit", 320, 200)
      val field = TextField.create("message", dialog, Rectangle(20, 120, 280, 28))
      dialog.add(field)
      dialog.children shouldBe Seq(field)
      field.text shouldBe "message"
      // The control is a real widget of the dialog: editing it round-trips.
      Ui.simulateTextFieldEdit(field, "a commit message")
      field.text shouldBe "a commit message"
      dialog.dispose()

  it should "dispose its controls when it is disposed" in:
    startApp()
    onUi:
      val dialog = Dialog.create("Dispose Controls", 320, 200)
      val field = TextField.create("", dialog, Rectangle(20, 120, 280, 28))
      dialog.add(field)
      dialog.dispose()
      dialog.isDisposed shouldBe true
      field.isDisposed shouldBe true