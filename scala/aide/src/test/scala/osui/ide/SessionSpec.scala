package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.BeforeAndAfterEach
import org.scalatest.matchers.should.Matchers
import osui.ide.files.FileTreePlugin
import osui.ide.problems.ProblemsPlugin
import osui.ide.xml.XmlPlugin
import osui.ui.MenuItem
import osui.ui.Ui
import osui.common.Rectangle
import osui.common.SplitOrientation

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * The session against a real native toolkit: the open project is remembered in
 * a file under the settings directory (the same `aide.settings.dir` override
 * the other specs use, so the real `~/.aide` is never touched), the boot opens
 * the command-line project over the remembered one, a project that no longer
 * exists is forgotten, and a started session remembers every project it opens.
 *
 * AppKit is not thread-safe, so every native call is pinned onto one dedicated
 * UI thread, as the host's own spec does. The pure file operations (save /
 * load / clear) need no boot; the ones that open a project do.
 */
class SessionSpec extends AnyFlatSpec with Matchers with BeforeAndAfterEach:

  override protected def afterEach(): Unit =
    try osui.ui.Window.closeAllForTests()
    finally super.afterEach()

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-session-test-ui")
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

  /** Point the session at a fresh temp directory, so the real home is untouched. */
  private def freshSettingsDir(): Path =
    val dir = Files.createTempDirectory("aide-session-settings")
    System.setProperty("aide.settings.dir", dir.toString)
    dir

  "Session" should "remember and forget the open project" in:
    val dir = freshSettingsDir()
    // Nothing remembered yet, and no file on disk.
    Session.load() shouldBe empty
    Files.exists(Session.file) shouldBe false

    // Remember a project…
    val proj = Files.createTempDirectory("aide-session-proj")
    Session.save(proj)
    Session.load() shouldBe Some(proj)
    Files.exists(Session.file) shouldBe true
    Files.readString(Session.file, StandardCharsets.UTF_8) shouldBe proj.toString

    // …and forget it again.
    Session.clear()
    Session.load() shouldBe empty
    Files.exists(Session.file) shouldBe false

  it should "forget a project that no longer exists" in:
    freshSettingsDir()
    val proj = Files.createTempDirectory("aide-session-stale")
    Session.save(proj)
    Session.load() shouldBe Some(proj)

    // The directory goes away: a stale file remembers nothing, never throws.
    Files.delete(proj)
    Session.load() shouldBe empty

  it should "open the command-line project over the remembered one" in:
    startApp()
    onUi:
      freshSettingsDir()
      val app = IdeApp.boot()

      val remembered = Files.createTempDirectory("aide-session-remembered")
      Session.save(remembered)
      // With nothing on the command line the remembered project is the boot's.
      Session.initialProject(app, Seq.empty) shouldBe Some(remembered)

      // A command-line directory wins over it.
      val fromCmd = Files.createTempDirectory("aide-session-cmdline")
      Session.initialProject(app, Seq(fromCmd.toString)) shouldBe Some(fromCmd)

  it should "pass over a command-line argument that is not a directory" in:
    startApp()
    onUi:
      val dir = freshSettingsDir()
      val app = IdeApp.boot()

      // An argument that names a file, not a directory, is reported and passed
      // over — never fatal — and falls back to the remembered project (none).
      val notADir = dir.resolve("a-file.txt")
      Files.writeString(notADir, "not a directory", StandardCharsets.UTF_8)
      Session.initialProject(app, Seq(notADir.toString)) shouldBe empty

  it should "open the initial project and remember it on start" in:
    startApp()
    onUi:
      freshSettingsDir()
      val app = IdeApp.boot()

      val proj = Files.createTempDirectory("aide-session-start")
      Session.start(app, Seq(proj.toString))

      // The project is open…
      app.project shouldBe Some(proj)
      // …and remembered, so the next boot would reopen it.
      Session.load() shouldBe Some(proj)

  it should "remember nothing when no project is open at start" in:
    startApp()
    onUi:
      freshSettingsDir()
      val app = IdeApp.boot()

      // No command line and nothing remembered: no project opens, and no
      // session file is written.
      Session.start(app, Seq.empty)
      app.project shouldBe empty
      Files.exists(Session.file) shouldBe false

  it should "create the file tree, editor, and bottom Problems layout when no layout is saved" in:
    startApp()
    onUi:
      freshSettingsDir()
      val app = IdeApp.boot()
      Session.start(app, Seq.empty)

      app.windows should have length 1
      val window = app.windows.head
      window.panes should have length 3
      window.panes.head shouldBe app.panels.find(_.id == FileTreePlugin.PanelId).get.pane.get
      window.editorGroups should have length 1
      window.editorGroups.head.pane shouldBe window.panes(1)
      app.panels.find(_.id == ProblemsPlugin.PanelId).get.pane shouldBe Some(window.panes.last)
      app.menu("View").get.items.map(_.title) should contain (ProblemsPlugin.PanelTitle)
      val problems = app.panels.find(_.id == ProblemsPlugin.PanelId).get.content.get
        .asInstanceOf[osui.ui.Tree]
      app.reportProblem(IdeProblem("test-plugin", "example diagnostic"))
      problems.nodes.map(_.label) should contain ("Error  test-plugin  example diagnostic")
      window.split.orientation shouldBe SplitOrientation.Horizontal
      window.splitNodes.find(_.orientation == SplitOrientation.Vertical).get.dividerPosition should
        be > window.window.bounds.height / 2

  it should "route an activated XML problem to its plugin and select the error line" in:
    startApp()
    onUi:
      freshSettingsDir()
      val app = IdeApp.boot()
      val window = app.openWindow()
      val file = Files.createTempFile("aide-problem-navigation", ".xml")
      Files.writeString(file, "<root>\n  <child></root>", StandardCharsets.UTF_8)
      window.editorTabs.active.get.loadFile(file)

      val problem = app.problems.find(_.source == XmlPlugin.PluginId).getOrElse(
        fail("the XML plugin did not report its problem")
      )
      problem.line shouldBe Some(2)
      problem.offset shouldBe defined

      val tree = app.panels.find(_.id == ProblemsPlugin.PanelId).flatMap(_.content)
        .getOrElse(fail("the Problems tree was not created")).asInstanceOf[osui.ui.Tree]
      val row = tree.nodes.indexWhere(_.label.contains(XmlPlugin.PluginId))
      row should be >= 0
      Ui.simulateTreeActivate(tree, row)

      app.activeEditor.flatMap(_.path) shouldBe Some(file)
      app.activeEditor.get.textArea.selection.start shouldBe problem.offset.get

  it should "remove an empty Panels view when its view tab is closed" in:
    startApp()
    onUi:
      freshSettingsDir()
      val app = IdeApp.boot()
      val window = app.openWindow()
      val pane = window.panes.head
      pane.ensureEditorTabs()
      pane.ensurePanelGroup()

      pane.viewTabStrip.tabs should contain ("Panels")
      val panelViewIndex = pane.viewTabStrip.tabs.indexOf("Panels")
      Ui.simulateTabStripClose(pane.viewTabStrip, panelViewIndex)

      pane.viewTabStrip.tabs should not contain "Panels"
      pane.selectedView shouldBe Some("Editor")

  it should "add Problems below the editor when restoring an older saved layout" in:
    startApp()
    onUi:
      freshSettingsDir()
      val original = IdeApp.boot()
      original.openWindow()
      Session.saveWindowLayout(original)
      val oldLayout = Files.readString(Session.windowLayoutFile, StandardCharsets.UTF_8)
        .linesIterator.filterNot(_.contains(ProblemsPlugin.PanelId)).mkString("\n")
      Files.writeString(Session.windowLayoutFile, oldLayout, StandardCharsets.UTF_8)

      val restored = IdeApp.boot()
      Session.start(restored, Seq.empty)

      val window = restored.windows.head
      window.panes should have length 3
      window.editorGroups.head.pane shouldBe window.panes(1)
      restored.panels.find(_.id == ProblemsPlugin.PanelId).get.pane shouldBe Some(window.panes.last)

  it should "keep the File Tree selected and visible when Output is closed" in:
    startApp()
    onUi:
      freshSettingsDir()
      val project = Files.createTempDirectory("aide-close-output")
      Files.writeString(project.resolve("one.xml"), "<one/>", StandardCharsets.UTF_8)
      Files.writeString(project.resolve("two.txt"), "two", StandardCharsets.UTF_8)
      val app = IdeApp.boot()
      Session.start(app, Seq(project.toString))

      val window = app.windows.head
      val outputIndex = window.panes.head.panelTabs.dragPayloads.indexOf(IdeApp.OutputPanelId)
      outputIndex should be >= 0
      Ui.simulateTabStripClose(window.panes.head.panelTabs, outputIndex)

      val fileTree = app.panels.find(_.id == FileTreePlugin.PanelId).get
      val tree = fileTree.content.get.asInstanceOf[osui.ui.Tree]
      tree.nodes.map(_.label) should contain allOf ("one.xml", "two.txt")
      window.panes.head.panelStack.selectedIndex shouldBe
        window.panes.head.panelStack.children.indexOf(fileTree.content.get)

  it should "move the Editor view between the center and bottom of the default workspace" in:
    startApp()
    onUi:
      freshSettingsDir()
      val app = IdeApp.boot()
      Session.start(app, Seq.empty)
      val window = app.windows.head
      val group = window.editorGroups.head
      val editor = group.active.get
      val payload = group.surfaceId
      val bottom = window.panes.last
      val center = window.panes(1)

      val (bottomX, bottomY) = window.paneCenter(bottom)
      Ui.simulateWindowDrop(window.window, payload, bottomX, bottomY)
      window.editorTabsFor(editor).map(_.pane) shouldBe Some(bottom)

      val bottomPayload = bottom.editorTabs.get.surfaceId
      val (centerX, centerY) = window.paneCenter(center)
      Ui.simulateWindowDrop(window.window, bottomPayload, centerX, centerY)
      window.editorTabsFor(editor).map(_.pane) shouldBe Some(center)

  it should "restore window bounds, detached panels, tabs and dirty buffers" in:
    startApp()
    onUi:
      freshSettingsDir()
      val first = Files.createTempFile("aide-session-first", ".txt")
      val second = Files.createTempFile("aide-session-second", ".txt")
      Files.writeString(first, "disk first", StandardCharsets.UTF_8)
      Files.writeString(second, "disk second", StandardCharsets.UTF_8)

      val original = IdeApp.boot()
      val main = original.openWindow()
      main.editorTabs.removeUntitled()
      main.editorTabs.openOrFocus(first)
      main.editorTabs.openOrFocus(second)
      main.editorTabs.editors.head.text = "unsaved first"
      main.editorTabs.selectIndex(0)
      main.window.setBounds(Rectangle(40, 50, 1200, 800))
      val mainBounds = main.window.bounds
      val mainDivider = main.dividerPosition

      val output = original.panels.find(_.id == IdeApp.OutputPanelId).get
      original.detachPanel(output)
      val detached = original.windows.last
      detached.window.setBounds(Rectangle(100, 120, 640, 480))
      val detachedBounds = detached.window.bounds
      Session.saveWindowLayout(original)

      val restored = IdeApp.boot()
      Session.start(restored, Seq.empty)

      restored.windows should have length 2
      val restoredMain = restored.windows.head
      restoredMain.window.bounds shouldBe mainBounds
      restoredMain.dividerPosition shouldBe mainDivider
      restoredMain.editorTabs.editors.map(_.path) shouldBe Seq(Some(first), Some(second))
      restoredMain.editorTabs.strip.selectedIndex shouldBe 0
      restoredMain.editorTabs.editors.head.text shouldBe "unsaved first"
      restoredMain.editorTabs.editors.head.isDirty shouldBe true

      val restoredDetached = restored.windows.last
      restoredDetached.window.bounds shouldBe detachedBounds
      restoredDetached.rightPane.isVisible shouldBe false
      restored.panels.find(_.id == IdeApp.OutputPanelId).flatMap(_.window) shouldBe
        Some(restoredDetached)

  it should "restore recursive splits, pane assignments, and editor groups" in:
    startApp()
    onUi:
      freshSettingsDir()
      val first = Files.createTempFile("aide-session-pane-first", ".txt")
      val second = Files.createTempFile("aide-session-pane-second", ".txt")
      Files.writeString(first, "disk first", StandardCharsets.UTF_8)
      Files.writeString(second, "disk second", StandardCharsets.UTF_8)

      val original = IdeApp.boot()
      val main = original.openWindow()
      main.editorTabs.removeUntitled()
      val firstEditor = main.editorTabs.openOrFocus(first)
      firstEditor.text = "unsaved in first pane"
      main.splitActive(SplitOrientation.Vertical)
      val secondPane = main.panes.last
      main.setActivePane(secondPane)
      main.editorTabsForActivePane.openOrFocus(second)
      val output = original.panels.find(_.id == IdeApp.OutputPanelId).get
      original.movePanel(output, main, secondPane)
      main.split.dividerPosition = 330
      val nestedSplit = main.splitNodes.find(_.orientation == SplitOrientation.Vertical).get
      nestedSplit.dividerPosition = 310
      main.setActivePane(secondPane)
      val expectedLayout = main.workspaceSnapshot
      Session.saveWindowLayout(original)
      val savedYaml = Files.readString(Session.windowLayoutFile, StandardCharsets.UTF_8)
      savedYaml should include ("children:")
      savedYaml should not include ("child.count")

      val restored = IdeApp.boot()
      Session.start(restored, Seq.empty)

      val restoredMain = restored.windows.head
      restoredMain.panes should have length 3
      restoredMain.split.orientation shouldBe SplitOrientation.Horizontal
      restoredMain.split.dividerPosition shouldBe 330
      val restoredNested = restoredMain.splitNodes.find(
        _.orientation == SplitOrientation.Vertical
      ).get
      restoredNested.dividerPosition shouldBe 310
      restoredMain.workspaceSnapshot shouldBe expectedLayout
      val restoredFirstEditor = restoredMain.editorGroups.find(_.hasFile(first)).get.active.get
      restoredFirstEditor.text shouldBe "unsaved in first pane"
      restoredFirstEditor.isDirty shouldBe true
      restoredMain.editorGroups.find(_.hasFile(second)).get.active.get.text shouldBe "disk second"
      restored.panels.find(_.id == IdeApp.OutputPanelId).flatMap(_.pane) shouldBe
        restoredMain.panes.lastOption

  it should "restore multiple file-tree instances to their saved windows" in:
    startApp()
    onUi:
      freshSettingsDir()
      val original = IdeApp.boot()
      val first = original.openWindow()
      val second = original.openWindow()
      val view = original.menu("View").get.items
        .find(_.title == FileTreePlugin.ViewTitle)
        .get
        .asInstanceOf[MenuItem]
      Ui.simulateMenuItemClick(view)

      val trees = original.panels.filter(_.id.startsWith(FileTreePlugin.PanelId))
      trees.map(_.window) shouldBe Seq(Some(first), Some(second))
      Session.saveWindowLayout(original)

      val restored = IdeApp.boot()
      Session.start(restored, Seq.empty)

      val restoredTrees = restored.panels
        .filter(_.id.startsWith(FileTreePlugin.PanelId))
        .sortBy(_.id)
      restoredTrees.map(_.id) shouldBe trees.map(_.id).sortBy(identity)
      restoredTrees.map(_.window.map(_.id)) shouldBe Seq(
        Some(restored.windows.head.id),
        Some(restored.windows.last.id)
      )

  it should "keep panels closed when restoring a saved session" in:
    startApp()
    onUi:
      freshSettingsDir()
      val original = IdeApp.boot()
      val window = original.openWindow()
      original.panels.foreach: panel =>
        val index = window.panelTabs.dragPayloads.indexOf(panel.id)
        if index >= 0 then Ui.simulateTabStripClose(window.panelTabs, index)
      original.panels.forall(_.closed) shouldBe true
      Session.saveWindowLayout(original)

      val restored = IdeApp.boot()
      Session.start(restored, Seq.empty)

      restored.panels.forall(_.closed) shouldBe true

  it should "populate the restored project tree" in:
    startApp()
    onUi:
      freshSettingsDir()
      val project = Files.createTempDirectory("aide-session-project-tree")
      Files.writeString(project.resolve("notes.txt"), "notes", StandardCharsets.UTF_8)
      Files.writeString(project.resolve("data.xml"), "<root/>", StandardCharsets.UTF_8)
      val original = IdeApp.boot()
      Session.start(original, Seq(project.toString))
      Session.saveWindowLayout(original)
      original.shutdown()
      osui.ui.Window.closeAllForTests()

      val restored = IdeApp.boot()
      Session.start(restored, Seq.empty)

      restored.project shouldBe Some(project)
      val treePanel = restored.panels.find(_.id == FileTreePlugin.PanelId).get
      val tree = treePanel.content.get.asInstanceOf[osui.ui.Tree]
      tree.nodes.map(_.label) should contain allOf ("notes.txt", "data.xml")

  it should "restore same-file editors as a shared document" in:
    startApp()
    onUi:
      freshSettingsDir()
      val file = Files.createTempFile("aide-session-shared", ".txt")
      Files.writeString(file, "on disk", StandardCharsets.UTF_8)
      val original = IdeApp.boot()
      val first = original.openWindow()
      val second = original.openWindow()
      val left = first.editorTabs.openOrFocus(file)
      val right = second.editorTabs.openOrFocus(file)
      left.text = "unsaved shared text"
      right.text shouldBe "unsaved shared text"
      Session.saveWindowLayout(original)

      val restored = IdeApp.boot()
      Session.start(restored, Seq.empty)

      val restoredLeft = restored.windows.head.editorGroups.flatMap(_.editors)
        .find(_.path.contains(file)).get
      val restoredRight = restored.windows.last.editorGroups.flatMap(_.editors)
        .find(_.path.contains(file)).get
      restoredLeft.text shouldBe "unsaved shared text"
      restoredRight.text shouldBe "unsaved shared text"
      restoredRight.isDirty shouldBe true

      Ui.simulateTextAreaEdit(restoredRight.textArea, "edited after restore")
      restoredLeft.text shouldBe "edited after restore"

  it should "ignore malformed window-layout data and report the failure" in:
    startApp()
    onUi:
      freshSettingsDir()
      Files.writeString(Session.windowLayoutFile, "window.count=not-a-number")
      val app = IdeApp.boot()
      Session.start(app, Seq.empty)
      app.windows should have length 1
      app.panels.find(_.id == IdeApp.OutputPanelId).flatMap(_.window) shouldBe
        app.windows.headOption
      app.panels.find(_.id == IdeApp.OutputPanelId).flatMap(_.content).get.text should
        include ("could not restore window layout")

  it should "skip saved tabs whose files no longer exist" in:
    startApp()
    onUi:
      freshSettingsDir()
      val file = Files.createTempFile("aide-session-stale-tab", ".txt")
      Files.writeString(file, "temporary", StandardCharsets.UTF_8)

      val original = IdeApp.boot()
      val window = original.openWindow()
      window.editorTabs.removeUntitled()
      window.editorTabs.openOrFocus(file)
      Session.saveWindowLayout(original)
      Files.delete(file)

      val restored = IdeApp.boot()
      Session.start(restored, Seq.empty)
      restored.windows should have length 1
      restored.windows.head.editorTabs.count shouldBe 0
      restored.panels.find(_.id == IdeApp.OutputPanelId).flatMap(_.content).get.text should
        include ("could not open")
