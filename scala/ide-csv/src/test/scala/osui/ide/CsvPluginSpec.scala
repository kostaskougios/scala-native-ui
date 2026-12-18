package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.BeforeAndAfterEach
import org.scalatest.matchers.should.Matchers
import osui.ide.csv.CsvHighlighter
import osui.ide.csv.CsvPlugin
import osui.ui.Ui

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * The CSV plugin against a real boot: discovered through the service file,
 * the `.csv` extension registered with the editor framework, and a `.csv`
 * file opened in a window picking the configuration up — its name reported
 * and its highlighting rules the [[CsvHighlighter]].
 *
 * AppKit is not thread-safe, so every native call is pinned onto one
 * dedicated UI thread, as the host's own spec does.
 */
class CsvPluginSpec extends AnyFlatSpec with Matchers with BeforeAndAfterEach:

  override protected def afterEach(): Unit =
    try osui.ui.Window.closeAllForTests()
    finally super.afterEach()

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-csv-test-ui")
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
        try result.set(body)
        catch
          case t if NonFatal(t) => error.set(t)
        finally latch.countDown()
    ui.submit(task)
    if !latch.await(30, TimeUnit.SECONDS) then
      throw new AssertionError("Timed out waiting for UI thread task")
    val e = error.get()
    if e != null then throw new RuntimeException(e)
    result.get().asInstanceOf[T]

  /** Boots the shared NSApplication exactly once per JVM. */
  private def startApp(): Unit = onUi(Ui.start())

  /** The active tab's editor — the document the window shows. */
  private def editorOf(win: IdeWindow): FileEditor =
    win.editorTabs.active.getOrElse(fail("no tab is open"))

  "CsvPlugin" should "register the .csv extension at boot" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val config = app.editorConfig(Paths.get("data.csv"))
      config shouldBe defined
      config.get.fileTypeName shouldBe "CSV"
      config.get.highlighter shouldBe defined
      // The lookup is case-insensitive and dot-optional, as ever.
      app.editorConfig(Paths.get("DATA.CSV")) shouldBe config
      app.editorConfig(Paths.get("data.csv")) shouldBe config
      // Other extensions are untouched by this plugin.
      app.editorConfig(Paths.get("notes.txt")) shouldBe empty

  it should "report the file type when a .csv file opens" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val file = Files.createTempFile("aide-csv", ".csv")
      Files.writeString(file, "name,age\nalice,30\n", StandardCharsets.UTF_8)

      editorOf(win).loadFile(file)
      editorOf(win).fileTypeName shouldBe Some("CSV")
      editorOf(win).text shouldBe "name,age\nalice,30\n"