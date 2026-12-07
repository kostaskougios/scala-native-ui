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
 * Verifies the JNI-backed folder chooser against a real AppKit open panel: the
 * picked path (which round-trips exactly), the text contract (path as text),
 * enabled, visibility, bounds, and the file-chosen event (fired for a user
 * pick, silent for a programmatic write).
 *
 * A folder chooser is a file chooser whose panel picks directories instead of
 * files; the panel itself is modal and driven by the user, so a real pick cannot
 * be exercised headlessly — the event is driven through the same target method
 * the panel's result would, so registration and dispatch are genuinely
 * exercised. Written against the OS-neutral `osui.ui` API, and pinned onto one
 * dedicated UI thread because AppKit is not thread-safe; throwables are rethrown
 * on the test thread so failures are never silently swallowed.
 */
class FolderChooserSpec extends AnyFlatSpec with Matchers:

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
  private val Documents = "/tmp/Documents"
  private val Projects  = "/tmp/Projects"

  "FolderChooser" should "create a native folder chooser" in:
    startApp()
    onUi:
      val win = Window.create("Folder Test", 320, 240)
      val chooser = FolderChooser.create(win)
      chooser.id should not be 0L
      chooser.isEnabled shouldBe true
      chooser.isVisible shouldBe true
      chooser.path shouldBe ""

  it should "set and read back its path" in:
    startApp()
    onUi:
      val win = Window.create("Folder Value Test", 320, 240)
      val chooser = FolderChooser.create(win)

      chooser.path = Documents
      chooser.path shouldBe Documents

      // Another path round-trips too.
      chooser.path = Projects
      chooser.path shouldBe Projects

  it should "round-trip its path as text" in:
    startApp()
    onUi:
      val win = Window.create("Folder Text Test", 320, 240)
      val chooser = FolderChooser.create(win)

      chooser.path = Documents
      chooser.text shouldBe Documents

      // Writing the text moves the path, silently.
      chooser.text = Projects
      chooser.path shouldBe Projects

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Folder Enabled Test", 320, 240)
      val chooser = FolderChooser.create(win)
      chooser.isEnabled shouldBe true
      chooser.setEnabled(false)
      chooser.isEnabled shouldBe false
      chooser.setEnabled(true)
      chooser.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Folder Visible Test", 320, 240)
      val chooser = FolderChooser.create(win)
      chooser.isVisible shouldBe true
      chooser.setVisible(false)
      chooser.isVisible shouldBe false
      chooser.setVisible(true)
      chooser.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Folder Bounds Test", 320, 240)
      val chooser = FolderChooser.create(win, Rectangle(10, 20, 200, 28))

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

  it should "fire a file-chosen event when the user picks a folder" in:
    startApp()
    onUi:
      val win = Window.create("Folder SelEvent Test", 320, 240)
      val chooser = FolderChooser.create(win)

      var fired = 0
      var seenId = -1L
      var seenPath = ""
      chooser.onFileChosen: e =>
        fired += 1
        seenId = e.componentId
        seenPath = e.path

      Ui.simulateFolderChooserChange(chooser, Documents)

      fired shouldBe 1
      seenId shouldBe chooser.id
      seenPath shouldBe Documents
      chooser.path shouldBe Documents

  it should "not fire an event when the path is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Folder Silent Test", 320, 240)
      val chooser = FolderChooser.create(win)

      val fired = new AtomicInteger(0)
      chooser.onFileChosen(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      chooser.path = Documents
      fired.get() shouldBe 0
      chooser.path shouldBe Documents

      // Neither does writing the text.
      chooser.text = Projects
      fired.get() shouldBe 0
      chooser.path shouldBe Projects

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Folder MultiListener Test", 320, 240)
      val chooser = FolderChooser.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      chooser.onFileChosen(_ => first.incrementAndGet())
      chooser.onFileChosen(_ => second.incrementAndGet())

      Ui.simulateFolderChooserChange(chooser, Documents)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Folder Off Test", 320, 240)
      val chooser = FolderChooser.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = chooser.onFileChosen(_ => kept.incrementAndGet())
      val removedSub = chooser.onFileChosen(_ => removed.incrementAndGet())

      chooser.offFileChosen(removedSub)

      Ui.simulateFolderChooserChange(chooser, Documents)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      chooser.offFileChosen(keptSub)
      Ui.simulateFolderChooserChange(chooser, Projects)

      kept.get() shouldBe 1

  it should "not fire an event for a different folder chooser" in:
    startApp()
    onUi:
      val win = Window.create("Folder Isolation Test", 320, 320)
      val a = FolderChooser.create(win, Rectangle(20, 240, 200, 28))
      val b = FolderChooser.create(win, Rectangle(20, 190, 200, 28))

      val hits = new AtomicInteger(0)
      a.onFileChosen(_ => hits.incrementAndGet())

      Ui.simulateFolderChooserChange(b, Documents)
      hits.get() shouldBe 0

      Ui.simulateFolderChooserChange(a, Documents)
      hits.get() shouldBe 1

  it should "not share events with a file chooser in one window" in:
    startApp()
    onUi:
      val win = Window.create("Folder FileIsolation Test", 320, 320)
      val folder = FolderChooser.create(win, Rectangle(20, 240, 200, 28))
      val file = FileChooser.create(win, Rectangle(20, 190, 200, 28))

      val folderHits = new AtomicInteger(0)
      val fileHits = new AtomicInteger(0)
      folder.onFileChosen(_ => folderHits.incrementAndGet())
      file.onFileChosen(_ => fileHits.incrementAndGet())

      // Picking in one must not fire the other's listeners.
      Ui.simulateFolderChooserChange(folder, Documents)
      folderHits.get() shouldBe 1
      fileHits.get() shouldBe 0

      Ui.simulateFileChooserChange(file, "/tmp/example.txt")
      folderHits.get() shouldBe 1
      fileHits.get() shouldBe 1

  it should "coexist with a combo box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Folder MixedWidgets Test", 320, 360)
      val chooser = FolderChooser.create(win, Rectangle(20, 280, 200, 28))
      val combo = ComboBox.create(Seq("Milk", "Water"), win, Rectangle(20, 220, 200, 28))
      val label = Label.create("pick a drink", win, Rectangle(20, 190, 200, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 160, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 100, 140, 40))

      combo.onSelectionChanged(e => label.text = s"chose ${combo.items(e.selectedIndex)}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      // The chooser holds its path while the other widgets stay interactive.
      Ui.simulateFolderChooserChange(chooser, Documents)
      Ui.simulateComboBoxSelect(combo, 1)
      label.text shouldBe "chose Water"
      chooser.path shouldBe Documents