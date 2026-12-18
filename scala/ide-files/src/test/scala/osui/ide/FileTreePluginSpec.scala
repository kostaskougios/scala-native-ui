package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.BeforeAndAfterEach
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle
import osui.common.SplitOrientation
import osui.common.VerticalAlignment
import osui.ide.files.FileTreePlugin
import osui.ui.MenuItem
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
 * The file tree plugin against a real boot: the panel docks at boot and in a
 * new window, the tree fills from the open project (directories first), a
 * file activation opens it in the editor and a directory activation toggles
 * its expansion, the tree refreshes on project change and empties on project
 * close, the content is rebuilt when the last window closes and reopens, and
 * it keeps working when the panel moves between windows.
 *
 * The nodes carry their icons — a folder for a directory, the icon the
 * editor framework registered for a file's type, a generic document when the
 * type has none — and the plugin watches the root folder: a change under the
 * IDE refreshes the tree, both when the check is driven directly and when a
 * real timer tick fires it from the timer's own thread.
 *
 * AppKit is not thread-safe, so every native call is pinned onto one
 * dedicated UI thread, as the host's own spec does. The plugin is discovered
 * through the service file on this module's test classpath.
 */
class FileTreePluginSpec extends AnyFlatSpec with Matchers with BeforeAndAfterEach:

  override protected def afterEach(): Unit =
    try osui.ui.Window.closeAllForTests()
    finally super.afterEach()

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-files-test-ui")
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

  /** A small project: a directory with two files and a nested file. */
  private def makeProject(): Path =
    val dir = Files.createTempDirectory("aide-files-proj")
    Files.createDirectories(dir.resolve("notes"))
    Files.writeString(dir.resolve("alpha.txt"), "alpha content", StandardCharsets.UTF_8)
    Files.writeString(dir.resolve("zebra.md"), "# zebra", StandardCharsets.UTF_8)
    Files.writeString(dir.resolve("notes").resolve("inner.txt"), "inner content",
      StandardCharsets.UTF_8)
    dir

  /** The plugin's tree widget — the panel's content, once it has been built. */
  private def projectTree(app: IdeApp): Tree =
    val panel = app.panels.find(_.id == FileTreePlugin.PanelId).get
    panel.content.get.asInstanceOf[Tree]

  /** Wait until `cond` holds, up to `timeoutMs`; fail the test when it never
    * does. The real-tick watch test uses it to wait for the timer's poll. */
  private def waitFor(what: String, timeoutMs: Long = 8000)(cond: => Boolean): Unit =
    val deadline = System.currentTimeMillis() + timeoutMs
    while !cond && System.currentTimeMillis() < deadline do Thread.sleep(50)
    withClue(what) { cond shouldBe true }

  "FileTreePlugin" should "dock the project panel at boot" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val panel = app.panels.find(_.id == FileTreePlugin.PanelId)
      panel shouldBe defined
      panel.get.title shouldBe "Project"
      // Undocked, content-less, until a window opens.
      panel.get.window shouldBe empty
      panel.get.content shouldBe empty

  it should "dock the panel in a new window with a tree" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val panel = app.panels.find(_.id == FileTreePlugin.PanelId).get
      panel.window shouldBe Some(win)
      panel.content.get shouldBe a [Tree]

  it should "open an independent File Tree view in the active window" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val first = app.openWindow()
      app.openWindow()
      val original = app.panels.find(_.id == FileTreePlugin.PanelId).get
      original.window shouldBe Some(first)
      first.activate()
      app.activeWindow shouldBe Some(first)
      app.menu("View").get.items.map(_.title) should contain (FileTreePlugin.ViewTitle)
      val item = app.menu("View").get.items
        .find(_.title == FileTreePlugin.ViewTitle)
        .get
        .asInstanceOf[MenuItem]

      Ui.simulateMenuItemClick(item)

      val secondTree = app.panels.find(p => p.id != original.id && p.title == "Project").get
      secondTree.window shouldBe Some(first)
      secondTree.pane shouldBe Some(first.activePane)
      first.activePane.panelStack.children should contain (secondTree.content.get)
      original.window shouldBe Some(first)

  it should "close an individual file tree and allow a fresh one to be opened" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val treePanel = app.panels.find(_.id == FileTreePlugin.PanelId).get
      val tabIndex = win.panelTabs.dragPayloads.indexOf(treePanel.id)
      tabIndex should be >= 0

      Ui.simulateTabStripClose(win.panelTabs, tabIndex)

      treePanel.closed shouldBe true
      treePanel.content shouldBe None
      treePanel.pane shouldBe None
      val openTree = app.menu("View").get.items
        .find(_.title == FileTreePlugin.ViewTitle)
        .get
        .asInstanceOf[MenuItem]
      Ui.simulateMenuItemClick(openTree)
      val reopened = app.panels.filter(_.id.startsWith(FileTreePlugin.PanelId)).last
      reopened.id should not be treePanel.id
      reopened.window shouldBe Some(win)

  it should "open repeated file trees as independent movable instances" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val first = app.openWindow()
      val second = app.openWindow()
      val third = app.openWindow()
      app.setProject(makeProject())
      val original = app.panels.find(_.id == FileTreePlugin.PanelId).get
      val originalTree = original.content.get.asInstanceOf[Tree]
      originalTree.isExpanded(1) shouldBe false

      val item = app.menu("View").get.items
        .find(_.title == FileTreePlugin.ViewTitle)
        .get
        .asInstanceOf[MenuItem]
      Ui.simulateMenuItemClick(item)
      val secondTreePanel = app.panels.filter(_.id.startsWith(FileTreePlugin.PanelId)).last
      secondTreePanel.window shouldBe Some(third)
      val secondTree = secondTreePanel.content.get.asInstanceOf[Tree]
      Ui.simulateTreeActivate(secondTree, 1)
      secondTree.isExpanded(1) shouldBe true
      originalTree.isExpanded(1) shouldBe false

      Ui.simulateMenuItemClick(item)
      val thirdTreePanel = app.panels.filter(_.id.startsWith(FileTreePlugin.PanelId)).last
      thirdTreePanel.window shouldBe Some(third)
      thirdTreePanel.id should not be secondTreePanel.id
      app.panels.count(_.id.startsWith(FileTreePlugin.PanelId)) shouldBe 3

      app.movePanel(secondTreePanel, second)
      secondTreePanel.window shouldBe Some(second)
      first.panels should contain (original)

  it should "resize the file tree with its IDE window" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val tree = projectTree(app)
      val initialTreeBounds = tree.bounds
      val initialDockWidth = win.leftPane.bounds.width

      win.window.setBounds(Rectangle(0, 0, 1200, 800))

      win.leftPane.bounds.width shouldBe initialDockWidth
      tree.bounds.width shouldBe initialTreeBounds.width
      tree.bounds.height should be > initialTreeBounds.height
      tree.bounds.height shouldBe win.panelStack.bounds.height

      win.split.dividerPosition = 350
      tree.bounds.width shouldBe 350

  it should "fill the tree from the open project, directories first" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.openWindow()
      val dir = makeProject()
      app.setProject(dir)

      val tree = projectTree(app)
      tree.nodes.map(_.label) shouldBe Seq(
        dir.getFileName.toString, "notes", "alpha.txt", "zebra.md", "inner.txt"
      )
      tree.nodes.map(_.parent) shouldBe Seq(-1, 0, 0, 0, 1)
      tree.verticalAlignment shouldBe VerticalAlignment.Center
      // The root starts expanded, so its top level shows at once.
      tree.isExpanded(0) shouldBe true

  it should "open a file in the editor when its node is activated" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val dir = makeProject()
      app.setProject(dir)

      val tree = projectTree(app)
      // Node 2 is alpha.txt: root, notes, alpha.txt, …
      Ui.simulateTreeActivate(tree, 2)
      editorOf(win).path shouldBe Some(dir.resolve("alpha.txt"))
      editorOf(win).text shouldBe "alpha content"

  it should "open a file in the editor nearest to the file tree pane" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val dir = makeProject()
      app.setProject(dir)

      val tree = projectTree(app)
      win.splitActive(SplitOrientation.Vertical)
      val targetPane = win.panes.last
      win.setActivePane(targetPane)
      win.editorTabsForActivePane.openNew()
      val treePanel = app.panels.find(_.content.contains(tree)).get
      app.showPanel(treePanel, win)

      Ui.simulateTreeActivate(tree, 2)

      targetPane.editorTabs.flatMap(_.active).map(_.path) shouldBe Some(
        Some(dir.resolve("alpha.txt"))
      )
      win.editorTabs.active.flatMap(_.path) shouldBe None
      targetPane.editorTabs.flatMap(_.active).map(_.text) shouldBe Some("alpha content")

  it should "create a new file in the project root when New File is activated" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.openWindow()
      val dir = makeProject()
      app.setProject(dir)

      val tree = projectTree(app)
      val menu = tree.contextMenu.get
      val items = menu.items.map(_.title)
      items should contain allOf ("New File", "New Directory")

      val newFileItem = menu.items.find(_.title == "New File").get
      Ui.simulateMenuItemClick(newFileItem.asInstanceOf[osui.ui.MenuItem])

      Files.exists(dir.resolve("untitled.txt")) shouldBe true
      // The tree refreshed: the new file shows up.
      projectTree(app).nodes.map(_.label) should contain ("untitled.txt")

  it should "create a new directory in the project root when New Directory is activated" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.openWindow()
      val dir = makeProject()
      app.setProject(dir)

      val tree = projectTree(app)
      val menu = tree.contextMenu.get
      val newDirItem = menu.items.find(_.title == "New Directory").get
      Ui.simulateMenuItemClick(newDirItem.asInstanceOf[osui.ui.MenuItem])

      Files.isDirectory(dir.resolve("new-folder")) shouldBe true
      projectTree(app).nodes.map(_.label) should contain ("new-folder")

  it should "create a new file in the selected directory when a directory is selected" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.openWindow()
      val dir = makeProject()
      app.setProject(dir)

      val tree = projectTree(app)
      // Select the "notes" directory (node 1).
      tree.selectedIndex = 1
      val menu = tree.contextMenu.get
      val newFileItem = menu.items.find(_.title == "New File").get
      Ui.simulateMenuItemClick(newFileItem.asInstanceOf[osui.ui.MenuItem])

      Files.exists(dir.resolve("notes").resolve("untitled.txt")) shouldBe true

  it should "toggle a directory's expansion when its node is activated" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.openWindow()
      app.setProject(makeProject())

      val tree = projectTree(app)
      tree.isExpanded(1) shouldBe false // "notes" starts collapsed
      Ui.simulateTreeActivate(tree, 1)
      tree.isExpanded(1) shouldBe true
      Ui.simulateTreeActivate(tree, 1)
      tree.isExpanded(1) shouldBe false

  it should "refresh the tree when the project changes" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.openWindow()
      app.setProject(makeProject())
      projectTree(app).nodes should have length 5

      val other = Files.createTempDirectory("aide-files-other")
      Files.writeString(other.resolve("solo.txt"), "", StandardCharsets.UTF_8)
      app.setProject(other)

      val tree = projectTree(app)
      tree.nodes.map(_.label) shouldBe Seq(other.getFileName.toString, "solo.txt")

  it should "empty the tree when the project closes" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.openWindow()
      app.setProject(makeProject())
      app.closeProject()
      projectTree(app).nodes shouldBe empty

  it should "rebuild the content when the last window closes and reopens" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      val dir = makeProject()
      app.setProject(dir)

      w1.close()
      val panel = app.panels.find(_.id == FileTreePlugin.PanelId).get
      panel.window shouldBe empty
      panel.content shouldBe empty

      // The project is still open: the next window's factory refills the tree.
      val w2 = app.openWindow()
      panel.window shouldBe Some(w2)
      val tree = projectTree(app)
      tree.nodes should have length 5
      tree.nodes.head.label shouldBe dir.getFileName.toString

  it should "keep the tree working when the panel moves between windows" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      val w2 = app.openWindow()
      app.setProject(makeProject())

      val panel = app.panels.find(_.id == FileTreePlugin.PanelId).get
      panel.window shouldBe Some(w1)
      app.movePanel(panel, w2)
      panel.window shouldBe Some(w2)

      // The same content, still wired: activating opens into the active
      // window — w2, the one opened last.
      val tree = projectTree(app)
      Ui.simulateTreeActivate(tree, 2)
      editorOf(w2).path shouldBe Some(app.project.get.resolve("alpha.txt"))

  it should "keep the tree visible and sized when dropped into an empty window" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val source = app.openWindow()
      app.setProject(makeProject())
      val panel = app.panels.find(_.id == FileTreePlugin.PanelId).get
      val tree = projectTree(app)

      val createWindow = app.menu("Window").get.items
        .find(_.title == "New Empty Window")
        .get
        .asInstanceOf[MenuItem]
      Ui.simulateMenuItemClick(createWindow)
      val target = app.windows.last
      target.editorTabs.count shouldBe 0

      Ui.simulateWindowDrop(target.window, panel.surfaceId)

      panel.window shouldBe Some(target)
      panel.content shouldBe Some(tree)
      target.rightPane.isVisible shouldBe false
      target.panelStack.children(target.panelStack.selectedIndex) shouldBe tree
      tree.isVisible shouldBe true
      tree.nodes should not be empty
      tree.bounds.width shouldBe target.panelStack.bounds.width
      tree.bounds.height shouldBe target.panelStack.bounds.height

      // The source selects its remaining panel rather than leaving its stack
      // with no visible card after the selected tree is removed.
      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      source.panelStack.children(source.panelStack.selectedIndex) shouldBe
        output.content.get

  it should "give every node its icon" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      // A file type with a registered icon. No other plugin is on this
      // module's test classpath, so the registry holds exactly this one: a
      // registered type's icon wins, and every other file falls back.
      app.registerFileEditor("note", EditorConfig("Note", icon = "curlybraces"))
      app.openWindow()
      val dir = makeProject()
      Files.writeString(dir.resolve("readme.note"), "# note", StandardCharsets.UTF_8)
      app.setProject(dir)

      val icons = projectTree(app).nodes.map(n => n.label -> n.icon).toMap
      icons(dir.getFileName.toString) shouldBe "folder"     // the root is a directory
      icons("notes") shouldBe "folder"                       // a directory
      icons("readme.note") shouldBe "curlybraces"            // the registered type
      icons("alpha.txt") shouldBe "doc"                      // a generic document
      icons("zebra.md") shouldBe "doc"                       // a generic document

  it should "refresh the tree when the root folder changes and check() is driven" in:
    startApp()
    // A poll interval too long to fire during the test: the real timer stays
    // silent, so `check()` — driven here directly — is the only refresh path,
    // which keeps the test deterministic.
    System.setProperty("aide.files.poll", "3600000")
    onUi:
      val app = IdeApp.boot()
      app.openWindow()
      val dir = makeProject()
      app.setProject(dir)
      val tree = projectTree(app)
      tree.nodes.map(_.label) should have length 5

      // A file appears in the root folder — the folder's mtime moves.
      Files.writeString(dir.resolve("late.txt"), "", StandardCharsets.UTF_8)
      // The tree has not refreshed on its own (the timer is silent) …
      tree.nodes.map(_.label) should not contain "late.txt"
      // … until the watch checks.
      val plugin = app.plugins
        .find(_.id == FileTreePlugin.PluginId)
        .get
        .asInstanceOf[FileTreePlugin]
      plugin.check()
      tree.nodes.map(_.label) should contain("late.txt")

      // Stop the watch so its timer does not outlive the test.
      app.closeProject()

  it should "refresh every tree when a nested directory changes" in:
    startApp()
    System.setProperty("aide.files.poll", "3600000")
    onUi:
      val app = IdeApp.boot()
      val first = app.openWindow()
      val second = app.openWindow()
      val dir = makeProject()
      app.setProject(dir)
      val item = app.menu("View").get.items
        .find(_.title == FileTreePlugin.ViewTitle)
        .get
        .asInstanceOf[MenuItem]
      Ui.simulateMenuItemClick(item)

      val trees = app.panels
        .filter(_.id.startsWith(FileTreePlugin.PanelId))
        .flatMap(_.content.collect { case tree: Tree => tree })
      trees should have length 2
      trees.head.setExpanded(1, true)
      trees.head.selectedIndex = 1
      val lateFile = dir.resolve("notes").resolve("late.txt")
      Files.writeString(lateFile, "", StandardCharsets.UTF_8)

      val plugin = app.plugins.find(_.id == FileTreePlugin.PluginId).get
        .asInstanceOf[FileTreePlugin]
      plugin.check()

      trees.foreach(tree => tree.nodes.map(_.label) should contain ("late.txt"))
      trees.head.isExpanded(1) shouldBe true
      trees.head.selectedIndex shouldBe 1
      trees.last.isExpanded(1) shouldBe false
      trees.last.selectedIndex shouldBe -1
      app.panels.find(_.content.contains(trees.head)).flatMap(_.window) shouldBe Some(first)
      app.panels.find(_.content.contains(trees.last)).flatMap(_.window) shouldBe Some(second)
      Files.delete(lateFile)
      plugin.check()
      trees.foreach(tree => tree.nodes.map(_.label) should not contain "late.txt")
      app.closeProject()

  it should "refresh the tree when the root folder changes, on a real tick" in:
    startApp()
    // A short poll so the real timer fires quickly during the test — the
    // decisive probe that the watch's native refresh marshals correctly from
    // the timer's own GCD thread, with no event loop running.
    System.setProperty("aide.files.poll", "100")
    onUi:
      val app = IdeApp.boot()
      app.openWindow()
      val dir = makeProject()
      app.setProject(dir)
      val tree = projectTree(app)
      tree.nodes.map(_.label) should have length 5

      // A file appears in the root folder; the watch's next poll — firing on
      // the timer's GCD thread — must pick it up and drive the native
      // setNodes from there.
      Files.writeString(dir.resolve("late.txt"), "", StandardCharsets.UTF_8)
      waitFor("the watch's tick refreshed the tree") {
        tree.nodes.map(_.label).contains("late.txt")
      }

      // Stop the watch so its timer does not outlive the test.
      app.closeProject()