package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.BeforeAndAfterEach
import org.scalatest.matchers.should.Matchers
import osui.ui.Ui
import osui.ide.xml.XmlPlugin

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
 * The XML plugin against a real boot: discovered through the service file, the
 * `.xml` extension registered with the editor framework — its name, its
 * highlighting rules, its document-derived autocomplete source and its `<`
 * trigger — and the format commands the "Format" submenu runs reformatting
 * the active editor (or leaving a malformed document alone).
 *
 * AppKit is not thread-safe, so every native call is pinned onto one
 * dedicated UI thread, as the host's own spec does.
 */
class XmlPluginSpec extends AnyFlatSpec with Matchers with BeforeAndAfterEach:

  override protected def afterEach(): Unit =
    try osui.ui.Window.closeAllForTests()
    finally super.afterEach()

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-xml-test-ui")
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

  /** A temporary `.xml` file holding `content`. */
  private def xmlFile(content: String): Path =
    val file = Files.createTempFile("aide-xml", ".xml")
    Files.writeString(file, content, StandardCharsets.UTF_8)
    file

  "XmlPlugin" should "register the .xml extension at boot" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val config = app.editorConfig(Paths.get("doc.xml"))
      config shouldBe defined
      config.get.fileTypeName shouldBe "XML"
      config.get.highlighter shouldBe defined
      config.get.completer shouldBe defined
      config.get.completionTriggers should contain ("<")
      // The lookup is case-insensitive and dot-optional, as ever.
      app.editorConfig(Paths.get("DOC.XML")) shouldBe config
      // Other extensions are untouched by this plugin.
      app.editorConfig(Paths.get("notes.txt")) shouldBe empty

  it should "report the file type when an .xml file opens" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      editorOf(win).loadFile(xmlFile("<note>hi</note>"))
      editorOf(win).fileTypeName shouldBe Some("XML")
      editorOf(win).text shouldBe "<note>hi</note>"

  it should "report XML problems for the edited document and clear them after a fix" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val file = xmlFile("<root><child></root>")
      val editor = editorOf(win)
      editor.loadFile(file)

      app.problems should have length 1
      app.problems.head.source shouldBe XmlPlugin.PluginId
      app.problems.head.path shouldBe Some(file)
      app.problems.head.message should include ("does not match")
      app.problems.head.line shouldBe Some(1)
      app.problems.head.column shouldBe defined

      Ui.simulateTextAreaEdit(editor.textArea, "<root><child/></root>")
      app.problems shouldBe empty

  it should "pretty-print the active editor when xml.format runs" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      editorOf(win).loadFile(xmlFile("<root><note>x</note></root>"))

      app.commands.run("xml.format") shouldBe true
      editorOf(win).text shouldBe "<root>\n  <note>x</note>\n</root>\n"
      // The reformat counts as a change: the document is dirty, saveable.
      editorOf(win).isDirty shouldBe true

  it should "re-indent the active editor when xml.reindent runs" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      editorOf(win).loadFile(xmlFile("<root>\n    <note>x</note>\n</root>\n"))

      app.commands.run("xml.reindent") shouldBe true
      editorOf(win).text shouldBe "<root>\n  <note>x</note>\n</root>\n"

  it should "leave a malformed document untouched" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      editorOf(win).loadFile(xmlFile("<a><b></a></b>"))

      // The command runs, the document refuses the format, and neither the
      // text nor the IDE is the worse for it.
      app.commands.run("xml.format") shouldBe true
      editorOf(win).text shouldBe "<a><b></a></b>"
