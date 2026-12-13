package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.ide.files.FileTreePlugin
import osui.ide.git.GitPlugin
import osui.ide.git.GitRunner
import osui.ide.settings.YamlSettings
import osui.ide.xml.XmlPlugin
import osui.ui.Tree
import osui.ui.Ui

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * The whole IDE against a real boot: every plugin in one app, discovered
 * through the service files on this module's classpath. The boot carries the
 * settings backend, the project panel and the output panel, the `.csv` and
 * `.xml` editor registrations; opening a repository project fills the file
 * tree and puts the Git menu in; files open in the editor; and the panels move
 * between windows and back, still wired.
 *
 * This is the integration the per-plugin specs each cover in isolation — the
 * one place they all run together, as `sbt aide/run` runs them.
 *
 * AppKit is not thread-safe, so every native call is pinned onto one
 * dedicated UI thread, as the host's own spec does. The settings plugin is
 * pointed at a fresh temp directory, so the real `~/.aide` is never touched.
 */
class AideIntegrationSpec extends AnyFlatSpec with Matchers:

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-integration-test-ui")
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

  /** Point the settings plugin at a fresh temp directory, polling fast. */
  private def freshSettingsDir(): Unit =
    val dir = Files.createTempDirectory("aide-integration-settings")
    System.setProperty("aide.settings.dir", dir.toString)
    System.setProperty("aide.settings.poll", "100")

  /**
   * A project that is a configured git repository, carrying one file of each
   * editor flavour the plugins register.
   */
  private def makeRepoProject(): Path =
    val dir = Files.createTempDirectory("aide-integration-proj")
    GitRunner.run(dir, "init", "-q")
    GitRunner.run(dir, "config", "user.name", "AIDE Test")
    GitRunner.run(dir, "config", "user.email", "aide@test.invalid")
    Files.writeString(dir.resolve("alpha.txt"), "alpha content", StandardCharsets.UTF_8)
    Files.writeString(dir.resolve("data.csv"), "name,age\nada,36\n", StandardCharsets.UTF_8)
    Files.writeString(
      dir.resolve("doc.xml"), "<root><note>hello</note></root>", StandardCharsets.UTF_8
    )
    dir

  /** The plugin's panel, by id. */
  private def panel(app: IdeApp, id: String) =
    app.panels.find(_.id == id).get

  "AIDE" should "boot with every plugin loaded" in:
    startApp()
    freshSettingsDir()
    onUi:
      val app = IdeApp.boot()
      // Settings: the YAML backend replaced the in-memory default.
      app.settings shouldBe a [YamlSettings]
      // Files: the project panel is registered.
      app.panels.map(_.id) should contain (FileTreePlugin.PanelId)
      // CSV and XML: the editor extensions are registered.
      val dir = Files.createTempDirectory("aide-integration-ext")
      app.editorConfig(dir.resolve("data.csv")) shouldBe defined
      app.editorConfig(dir.resolve("doc.xml")) shouldBe defined

  it should "fill the file tree and add the Git menu for a repository project" in:
    startApp()
    freshSettingsDir()
    onUi:
      val app = IdeApp.boot()
      app.openWindow()
      val dir = makeRepoProject()
      app.setProject(dir)

      // Files: the panel's tree lists the project, rooted at the project
      // directory. (The repository's own .git directory is part of the walk.)
      val tree = panel(app, FileTreePlugin.PanelId).content.get.asInstanceOf[Tree]
      val labels = tree.nodes.map(_.label)
      labels.head shouldBe dir.getFileName.toString
      labels should contain allOf ("alpha.txt", "data.csv", "doc.xml")
      // Git: the menu is in.
      app.menuBar.menus.map(_.title) should contain (GitPlugin.MenuTitle)

  it should "open a .csv and a .xml file and format the XML one" in:
    startApp()
    freshSettingsDir()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val dir = makeRepoProject()
      app.setProject(dir)

      app.openFile(dir.resolve("data.csv"))
      win.editor.path shouldBe Some(dir.resolve("data.csv"))
      win.editor.text shouldBe "name,age\nada,36\n"
      // The CSV editor configuration applies at open.
      win.editor.fileTypeName shouldBe Some("CSV")

      app.openFile(dir.resolve("doc.xml"))
      win.editor.path shouldBe Some(dir.resolve("doc.xml"))
      win.editor.text shouldBe "<root><note>hello</note></root>"
      win.editor.fileTypeName shouldBe Some("XML")

      // The command the XML plugin's "Format" submenu runs reformats the
      // open document.
      app.commands.run(XmlPlugin.PrettyCommand) shouldBe true
      win.editor.text shouldBe "<root>\n  <note>hello</note>\n</root>\n"

  it should "move the file tree and output panels between windows and back" in:
    startApp()
    freshSettingsDir()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      val w2 = app.openWindow()
      val dir = makeRepoProject()
      app.setProject(dir)

      val treePanel = panel(app, FileTreePlugin.PanelId)
      val outPanel = panel(app, IdeApp.OutputPanelId)
      // Both panels docked in the first window.
      treePanel.window shouldBe Some(w1)
      outPanel.window shouldBe Some(w1)

      // Into the second window…
      app.movePanel(treePanel, w2)
      app.movePanel(outPanel, w2)
      treePanel.window shouldBe Some(w2)
      outPanel.window shouldBe Some(w2)

      // …and back: the same content, still wired.
      app.movePanel(treePanel, w1)
      app.movePanel(outPanel, w1)
      treePanel.window shouldBe Some(w1)
      outPanel.window shouldBe Some(w1)

      val tree = treePanel.content.get.asInstanceOf[Tree]
      val labels = tree.nodes.map(_.label)
      labels.head shouldBe dir.getFileName.toString
      labels should contain allOf ("alpha.txt", "data.csv", "doc.xml")
      // The output panel still takes reports.
      app.reportInfo("integration: output still wired")
      outPanel.content shouldBe defined