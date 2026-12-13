package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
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
 * The host against a real native toolkit: booting builds the menus, commands
 * and output panel; windows open and dock the panels; panels move between
 * windows and survive the window that hosted them closing; the project change
 * listeners fire; and the editor opens and saves files.
 *
 * AppKit is not thread-safe, so every native call is pinned onto one
 * dedicated UI thread and throwables are rethrown on the test thread, so
 * failures are never silently swallowed. Written against the OS-neutral
 * behaviour of the host — no modal chooser is driven (its panel is modal and
 * user-driven), but everything around it is.
 */
class IdeAppSpec extends AnyFlatSpec with Matchers:

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-test-ui")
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

  "IdeApp" should "boot with the core menus, commands and output panel" in:
    startApp()
    onUi:
      val app = IdeApp.boot()

      // The menu bar carries the application menu first, then File and Edit;
      // a plugin could hang more off.
      app.menuBar.menus.map(_.title) should contain allOf ("AIDE", "File", "Edit")
      app.menuBar.menus.map(_.title).head shouldBe "AIDE"
      app.menu("AIDE") shouldBe defined
      app.menu("File") shouldBe defined
      app.menu("Edit") shouldBe defined
      app.menu("Nope") shouldBe empty

      // The core commands and their default bindings are in place.
      app.commands.hasCommand("file.open") shouldBe true
      app.commands.hasCommand("app.quit") shouldBe true
      app.commands.hasCommand("app.about") shouldBe true
      app.commands.bindingOf("file.open") shouldBe defined
      app.commands.bindingOf("editor.complete") shouldBe defined

      // The output panel is registered, undocked until a window opens.
      app.panels.map(_.id) should contain (IdeApp.OutputPanelId)
      app.windows shouldBe empty
      app.project shouldBe empty

  it should "open a window and dock the output panel in it" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()

      app.windows shouldBe Seq(win)
      app.activeWindow shouldBe Some(win)

      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      output.window shouldBe Some(win)
      output.content shouldBe defined

      // The stack holds the placeholder card plus the docked panel.
      win.panelStack.children should have length 2
      win.panelStack.children should contain (output.content.get)
      win.panelStack.selectedIndex shouldBe 1

  it should "open a second window and dock panels registered before it" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()

      // A panel registered while a window is open docks straight away.
      val extra = new IdePanel("extra", "Extra", stack =>
        osui.ui.Label.create("extra", stack, IdeWindow.PanelArea)
      )
      app.registerPanel(extra)
      extra.window shouldBe Some(w1)

      // The next window docks whatever has no window yet.
      val lone = new IdePanel("lone", "Lone", stack =>
        osui.ui.Label.create("lone", stack, IdeWindow.PanelArea)
      )
      app.registerPanel(lone) // docks in w1
      val w2 = app.openWindow()
      app.windows shouldBe Seq(w1, w2)
      app.activeWindow shouldBe Some(w2)

  it should "notify project listeners when the project changes" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val dir = Files.createTempDirectory("aide-proj")

      val seen = new AtomicReference[Option[Option[Path]]](null)
      app.onProjectChanged(p => seen.set(Some(p)))

      app.setProject(dir)
      app.project shouldBe Some(dir)
      seen.get() shouldBe Some(Some(dir))

      // Closing the project notifies the listeners with None.
      app.closeProject()
      app.project shouldBe empty
      seen.get() shouldBe Some(None)

  it should "register file editors and look them up by extension" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val cfg = EditorConfig("CSV")
      app.registerFileEditor(".csv", cfg)
      app.registerFileEditor("txt", EditorConfig("Text"))

      app.editorConfig(Paths.get("data.csv")) shouldBe Some(cfg)
      // The lookup is case-insensitive and dot-optional.
      app.editorConfig(Paths.get("DATA.CSV")) shouldBe Some(cfg)
      app.editorConfig(Paths.get("notes.txt")) shouldBe Some(EditorConfig("Text"))
      app.editorConfig(Paths.get("README")) shouldBe empty
      app.editorConfig(Paths.get("archive.")) shouldBe empty

  it should "open and save a file through the editor" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()

      val file = Files.createTempFile("aide-doc", ".txt")
      Files.writeString(file, "hello", StandardCharsets.UTF_8)

      win.editor.loadFile(file)
      win.editor.text shouldBe "hello"
      win.editor.path shouldBe Some(file)
      win.editor.isDirty shouldBe false

      // A user edit dirties the document...
      win.editor.text = "hello world"
      win.editor.isDirty shouldBe true

      // ...and saving writes it and clears the flag.
      win.editor.save() shouldBe true
      Files.readString(file, StandardCharsets.UTF_8) shouldBe "hello world"
      win.editor.isDirty shouldBe false

  it should "open a file through the host into the active window" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.openWindow()

      val file = Files.createTempFile("aide-host", ".txt")
      Files.writeString(file, "via host", StandardCharsets.UTF_8)

      app.openFile(file)
      app.activeEditor.flatMap(_.path) shouldBe Some(file)
      app.activeEditor.map(_.text) shouldBe Some("via host")

  it should "move a panel between windows and back" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      val w2 = app.openWindow()

      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      // The first window docked it; the second found it already docked.
      output.window shouldBe Some(w1)

      app.movePanel(output, w2)
      output.window shouldBe Some(w2)
      w1.panelStack.children should not contain (output.content.get)
      w2.panelStack.children should contain (output.content.get)

      // And back again.
      app.movePanel(output, w1)
      output.window shouldBe Some(w1)
      w2.panelStack.children should not contain (output.content.get)
      w1.panelStack.children should contain (output.content.get)

  it should "move panels out of a window that closes" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      val w2 = app.openWindow()

      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      w1.close()

      // The closed window is gone and its panel moved to the survivor,
      // content and all (the factory is not asked to rebuild it).
      app.windows shouldBe Seq(w2)
      output.window shouldBe Some(w2)
      output.content shouldBe defined
      w2.panelStack.children should contain (output.content.get)

  it should "drop panels when the last window closes and rebuild them on the next" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      w1.close()

      // No window left: the panel is undocked, its content dropped.
      app.windows shouldBe empty
      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      output.window shouldBe empty
      output.content shouldBe empty

      // The next window rebuilds the content through the factory.
      val w2 = app.openWindow()
      output.window shouldBe Some(w2)
      output.content shouldBe defined