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
 * Verifies the JNI-backed save chooser against a real AppKit save panel: the
 * picked path (which round-trips exactly), the text contract (path as text),
 * enabled, visibility, bounds, and the file-chosen event (fired for a user
 * pick, silent for a programmatic write).
 *
 * A save chooser is a file chooser whose panel is a save panel; the panel
 * itself is modal and driven by the user, so a real pick cannot be exercised
 * headlessly — the event is driven through the same target method the panel's
 * result would, so registration and dispatch are genuinely exercised. Written
 * against the OS-neutral `osui.ui` API, and pinned onto one dedicated UI thread
 * because AppKit is not thread-safe; throwables are rethrown on the test thread
 * so failures are never silently swallowed.
 */
class SaveChooserSpec extends AnyFlatSpec with Matchers:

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

  // Two ASCII paths, which round-trip through the native layer exactly.
  private val Draft   = "/tmp/draft.txt"
  private val Final   = "/tmp/final.txt"

  "SaveChooser" should "create a native save chooser" in:
    startApp()
    onUi:
      val win = Window.create("Save Test", 320, 240)
      val chooser = SaveChooser.create(win)
      chooser.id should not be 0L
      chooser.isEnabled shouldBe true
      chooser.isVisible shouldBe true
      chooser.path shouldBe ""

  it should "set and read back its path" in:
    startApp()
    onUi:
      val win = Window.create("Save Value Test", 320, 240)
      val chooser = SaveChooser.create(win)

      chooser.path = Draft
      chooser.path shouldBe Draft

      // Another path round-trips too.
      chooser.path = Final
      chooser.path shouldBe Final

  it should "round-trip its path as text" in:
    startApp()
    onUi:
      val win = Window.create("Save Text Test", 320, 240)
      val chooser = SaveChooser.create(win)

      chooser.path = Draft
      chooser.text shouldBe Draft

      // Writing the text moves the path, silently.
      chooser.text = Final
      chooser.path shouldBe Final

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Save Enabled Test", 320, 240)
      val chooser = SaveChooser.create(win)
      chooser.isEnabled shouldBe true
      chooser.setEnabled(false)
      chooser.isEnabled shouldBe false
      chooser.setEnabled(true)
      chooser.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Save Visible Test", 320, 240)
      val chooser = SaveChooser.create(win)
      chooser.isVisible shouldBe true
      chooser.setVisible(false)
      chooser.isVisible shouldBe false
      chooser.setVisible(true)
      chooser.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Save Bounds Test", 320, 240)
      val chooser = SaveChooser.create(win, Rectangle(10, 20, 200, 28))

      val b = chooser.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 200
      b.height shouldBe 28

      chooser.setBounds(Rectangle(30, 40, 220, 32))
      val moved = chooser.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 220
      moved.height shouldBe 32

  it should "fire a file-chosen event when the user picks a destination" in:
    startApp()
    onUi:
      val win = Window.create("Save SelEvent Test", 320, 240)
      val chooser = SaveChooser.create(win)

      var fired = 0
      var seenId = -1L
      var seenPath = ""
      chooser.onFileChosen: e =>
        fired += 1
        seenId = e.componentId
        seenPath = e.path

      Ui.simulateSaveChooserChange(chooser, Draft)

      fired shouldBe 1
      seenId shouldBe chooser.id
      seenPath shouldBe Draft
      chooser.path shouldBe Draft

  it should "not fire an event when the path is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Save Silent Test", 320, 240)
      val chooser = SaveChooser.create(win)

      val fired = new AtomicInteger(0)
      chooser.onFileChosen(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      chooser.path = Draft
      fired.get() shouldBe 0
      chooser.path shouldBe Draft

      // Neither does writing the text.
      chooser.text = Final
      fired.get() shouldBe 0
      chooser.path shouldBe Final

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Save MultiListener Test", 320, 240)
      val chooser = SaveChooser.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      chooser.onFileChosen(_ => first.incrementAndGet())
      chooser.onFileChosen(_ => second.incrementAndGet())

      Ui.simulateSaveChooserChange(chooser, Draft)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Save Off Test", 320, 240)
      val chooser = SaveChooser.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = chooser.onFileChosen(_ => kept.incrementAndGet())
      val removedSub = chooser.onFileChosen(_ => removed.incrementAndGet())

      chooser.offFileChosen(removedSub)

      Ui.simulateSaveChooserChange(chooser, Draft)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      chooser.offFileChosen(keptSub)
      Ui.simulateSaveChooserChange(chooser, Final)

      kept.get() shouldBe 1

  it should "not share events with a file chooser in one window" in:
    startApp()
    onUi:
      val win = Window.create("Save FileIsolation Test", 320, 320)
      val save = SaveChooser.create(win, Rectangle(20, 240, 200, 28))
      val file = FileChooser.create(win, Rectangle(20, 190, 200, 28))

      val saveHits = new AtomicInteger(0)
      val fileHits = new AtomicInteger(0)
      save.onFileChosen(_ => saveHits.incrementAndGet())
      file.onFileChosen(_ => fileHits.incrementAndGet())

      // Picking in one must not fire the other's listeners.
      Ui.simulateSaveChooserChange(save, Draft)
      saveHits.get() shouldBe 1
      fileHits.get() shouldBe 0

      Ui.simulateFileChooserChange(file, "/tmp/example.txt")
      saveHits.get() shouldBe 1
      fileHits.get() shouldBe 1