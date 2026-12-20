package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.BeforeAndAfterEach
import org.scalatest.matchers.should.Matchers
import osui.common.Appearance
import osui.common.Rgb
import osui.common.SplitOrientation
import osui.common.Subscription
import osui.common.VerticalAlignment
import osui.ui.Button
import osui.ui.Dialog
import osui.ui.MenuItem
import osui.ui.RadioMenuItem
import osui.ui.TextArea
import osui.ui.TextField
import osui.ui.Ui

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import scala.collection.mutable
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
class IdeAppSpec extends AnyFlatSpec with Matchers with BeforeAndAfterEach:

  override protected def afterEach(): Unit =
    try osui.ui.Window.closeAllForTests()
    finally super.afterEach()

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

  /** The active tab's editor — the document the window shows. */
  private def editorOf(win: IdeWindow): FileEditor =
    win.editorTabs.active.getOrElse(fail("no tab is open"))

  "IdeApp" should "boot with the core menus, commands and output panel" in:
    startApp()
    onUi:
      val app = IdeApp.boot()

      // The menu bar carries the application menu first, then File, Edit and
      // View; a plugin could hang more off.
      app.menuBar.menus.map(_.title) should contain allOf (
        "AIDE", "File", "Edit", "View", "Window"
      )
      app.menuBar.menus.map(_.title).head shouldBe "AIDE"
      app.menu("AIDE") shouldBe defined
      app.menu("File") shouldBe defined
      app.menu("Edit") shouldBe defined
      app.menu("View") shouldBe defined
      app.menu("Window") shouldBe defined
      app.menu("Nope") shouldBe empty
      app.menu("View").get.items.map(_.title) should contain ("Editor")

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

  it should "create an editor from the View menu" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val before = win.editorTabs.count
      val editorItem = app.menu("View").get.items
        .find(_.title == "Editor")
        .get
        .asInstanceOf[MenuItem]

      Ui.simulateMenuItemClick(editorItem)

      win.editorTabs.count shouldBe before + 1
      win.editorTabs.active.flatMap(_.path) shouldBe empty

  it should "create an empty window and activate windows from the Window menu" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val source = app.openWindow()
      val menu = app.menu("Window").get
      val newEmpty = menu.items
        .find(_.title == "New Empty Window")
        .get
        .asInstanceOf[MenuItem]

      Ui.simulateMenuItemClick(newEmpty)

      val blank = app.windows.last
      blank.editorTabs.count shouldBe 0
      blank.panels shouldBe Seq.empty
      blank.panelStack.selectedIndex shouldBe 0
      menu.items.map(_.title) should contain (blank.title)

      blank.hide()
      val showBlank = menu.items
        .find(_.title == blank.title)
        .get
        .asInstanceOf[MenuItem]
      Ui.simulateMenuItemClick(showBlank)
      blank.isVisible shouldBe true

      // File > New Window retains its existing new-document behavior.
      app.commands.run("window.new") shouldBe true
      app.windows.last.editorTabs.count shouldBe 1
      app.windows should contain (source)

  it should "split the active pane in either orientation and remove a split" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val newEmpty = app.menu("Window").get.items
        .find(_.title == "New Empty Window")
        .get
        .asInstanceOf[MenuItem]
      Ui.simulateMenuItemClick(newEmpty)
      val win = app.windows.last
      win.paneCount shouldBe 1

      val splitHorizontal = app.menu("Window").get.items
        .find(_.title == "Split Horizontally")
        .get
        .asInstanceOf[MenuItem]
      Ui.simulateMenuItemClick(splitHorizontal)
      win.paneCount shouldBe 2
      win.splitNodes.last.orientation shouldBe SplitOrientation.Horizontal
      app.commands.run("window.splitVertical") shouldBe true
      win.paneCount shouldBe 3
      win.splitNodes.last.orientation shouldBe SplitOrientation.Vertical
      app.commands.run("window.removeSplit") shouldBe true
      win.paneCount shouldBe 2
      win.splitNodes.last.orientation shouldBe SplitOrientation.Horizontal

  it should "drop panels into the split pane under the pointer" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      win.setActivePane(win.panes.head)
      win.splitActive(SplitOrientation.Horizontal)
      val target = win.panes.last
      val (x, y) = win.paneCenter(target)

      Ui.simulateWindowDrop(win.window, output.id, x, y)

      output.pane shouldBe Some(target)
      target.panelStack.children should contain (output.content.get)

  it should "drop editor tabs into the split pane under the pointer" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val editor = win.editorTabs.active.get
      win.setActivePane(win.editorTabs.pane)
      win.splitActive(SplitOrientation.Vertical)
      val target = win.panes.last
      val (x, y) = win.paneCenter(target)

      Ui.simulateWindowDrop(win.window, app.editorDragPayload(editor), x, y)

      win.editorTabsFor(editor).map(_.pane) shouldBe Some(target)
      target.editorTabs.map(_.editors).get shouldBe Seq(editor)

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

  it should "enable native dragging and closing for whole view tabs" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val editorPane = win.editorTabs.pane
      editorPane.viewTabStrip.isClosable shouldBe true
      win.panelTabs.isClosable shouldBe true

      val editorViewIndex = editorPane.viewTabStrip.tabs.indexOf("Editor")
      Ui.simulateTabStripClose(editorPane.viewTabStrip, editorViewIndex)

      editorPane.editorTabs shouldBe None

  it should "highlight the active pane and close all movable views together" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val first = win.panes.head
      val second = win.panes.last
      win.setActivePane(first)
      val firstPalette = first.viewTabStrip.palette
      val secondPalette = second.viewTabStrip.palette
      firstPalette should not be secondPalette

      val closeAll = app.menu("View").get.items
        .find(_.title == "Close All Views")
        .get
        .asInstanceOf[MenuItem]
      Ui.simulateMenuItemClick(closeAll)

      win.editorGroups shouldBe empty
      app.panels.forall(_.closed) shouldBe true
      win.panes.foreach: pane =>
        pane.hasPanelGroup shouldBe false
        pane.editorTabs shouldBe None
        pane.selectedView shouldBe None
        pane.viewTabStrip.isVisible shouldBe true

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

      editorOf(win).loadFile(file)
      editorOf(win).text shouldBe "hello"
      editorOf(win).path shouldBe Some(file)
      editorOf(win).isDirty shouldBe false

      // A user edit dirties the document...
      editorOf(win).text = "hello world"
      editorOf(win).isDirty shouldBe true

      // ...and saving writes it and clears the flag.
      editorOf(win).save() shouldBe true
      Files.readString(file, StandardCharsets.UTF_8) shouldBe "hello world"
      editorOf(win).isDirty shouldBe false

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

  it should "name the window after the file the editor holds" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      win.title shouldBe "AIDE"

      val file = Files.createTempFile("aide-title", ".txt")
      Files.writeString(file, "hello", StandardCharsets.UTF_8)

      // Opening a file puts its name in front of the window's own name...
      editorOf(win).loadFile(file)
      win.title shouldBe s"${file.getFileName} — AIDE"

      // ...saving under another name follows the new one...
      val other = Files.createTempFile("aide-title-2", ".txt")
      editorOf(win).saveAs(other) shouldBe true
      win.title shouldBe s"${other.getFileName} — AIDE"

      // ...and closing the file's tab returns the window to its own name.
      win.editorTabs.close(editorOf(win))
      win.title shouldBe "AIDE"

  it should "open a window with one untitled tab" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()

      // The window boots with the empty document every window carried before
      // the tabs — one untitled tab, its card the one shown below the
      // placeholder stacked behind it.
      win.editorTabs.count shouldBe 1
      win.editorTabs.active.flatMap(_.path) shouldBe empty
      win.editorTabs.strip.tabs shouldBe Seq("Untitled")
      win.editorTabs.strip.verticalAlignment shouldBe VerticalAlignment.Center
      win.editorTabs.stack.selectedIndex shouldBe 1

  it should "open a file in a tab and reuse the tab when it opens again" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()

      val file = Files.createTempFile("aide-tabs", ".txt")
      Files.writeString(file, "hello", StandardCharsets.UTF_8)
      val other = Files.createTempFile("aide-tabs-2", ".txt")
      Files.writeString(other, "other", StandardCharsets.UTF_8)

      // Opening a file opens it in a tab of its own...
      win.editorTabs.openOrFocus(file)
      win.editorTabs.count shouldBe 2
      win.editorTabs.active.flatMap(_.path) shouldBe Some(file)
      win.editorTabs.openOrFocus(other)
      win.editorTabs.count shouldBe 3

      // ...and opening it again focuses the tab already holding it, never a
      // second one.
      win.editorTabs.openOrFocus(file)
      win.editorTabs.count shouldBe 3
      win.editorTabs.active.flatMap(_.path) shouldBe Some(file)
      win.editorTabs.active.map(_.text) shouldBe Some("hello")

  it should "synchronize edits between tabs holding the same file" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val first = app.openWindow()
      val second = app.openWindow()
      val file = Files.createTempFile("aide-shared-document", ".txt")
      Files.writeString(file, "initial", StandardCharsets.UTF_8)

      val left = first.editorTabs.openOrFocus(file)
      val right = second.editorTabs.openOrFocus(file)
      right.text shouldBe "initial"

      Ui.simulateTextAreaEdit(left.textArea, "edited in first window")
      right.text shouldBe "edited in first window"
      right.isDirty shouldBe true

      right.textArea.setSelection(right.text.length, right.text.length)
      Ui.simulateTextAreaType(right.textArea, " from second window")
      left.text shouldBe "edited in first window from second window"
      right.text shouldBe "edited in first window from second window"
      left.isDirty shouldBe true

      right.save() shouldBe true
      left.isDirty shouldBe false
      right.isDirty shouldBe false
      Files.readString(file, StandardCharsets.UTF_8) shouldBe
        "edited in first window from second window"

  it should "switch documents with the strip's selection" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()

      val file = Files.createTempFile("aide-switch", ".txt")
      Files.writeString(file, "one", StandardCharsets.UTF_8)
      win.editorTabs.openOrFocus(file)

      // The pick switches the shown document — and the title with it...
      Ui.simulateTabStripSelect(win.editorTabs.strip, 0)
      win.editorTabs.active.flatMap(_.path) shouldBe empty
      win.title shouldBe "AIDE"

      // ...and back again.
      Ui.simulateTabStripSelect(win.editorTabs.strip, 1)
      win.editorTabs.active.flatMap(_.path) shouldBe Some(file)
      win.title shouldBe s"${file.getFileName} — AIDE"

  it should "route clicks through the nested editor layout at every tab height" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      win.editorTabs.openNew()

      val strip = win.editorTabs.strip
      for y <- 0 until IdeWindow.TabHeight do
        val next = if strip.selectedIndex == 0 then 1 else 0
        strip.bridge.nSimulateTabStripMouseDown(strip.nativeHandle, next, y)
        withClue(s"at local y=$y: ")(strip.selectedIndex shouldBe next)

  it should "close a tab and select its neighbour" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()

      val file = Files.createTempFile("aide-close", ".txt")
      Files.writeString(file, "one", StandardCharsets.UTF_8)
      win.editorTabs.openOrFocus(file)

      // Closing the file's tab falls back to its neighbour — the untitled
      // document the window booted with.
      win.editorTabs.close(editorOf(win))
      win.editorTabs.count shouldBe 1
      win.editorTabs.active.flatMap(_.path) shouldBe empty

      // Closing the last tab leaves the placeholder, not an empty stack.
      win.editorTabs.close(editorOf(win))
      win.editorTabs.count shouldBe 0
      win.editorTabs.active shouldBe empty
      win.editorTabs.stack.selectedIndex shouldBe 0
      win.title shouldBe "AIDE"

  it should "close the tab selected by its close icon" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val file = Files.createTempFile("aide-close-icon", ".txt")
      Files.writeString(file, "one", StandardCharsets.UTF_8)
      win.editorTabs.openOrFocus(file)

      win.editorTabs.strip.bridge.nSimulateTabStripClose(
        win.editorTabs.strip.nativeHandle,
        0
      )

      win.editorTabs.count shouldBe 1
      win.editorTabs.active.flatMap(_.path) shouldBe Some(file)

  it should "mark the dirty tab without moving the selection" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()

      val file = Files.createTempFile("aide-dirty", ".txt")
      Files.writeString(file, "hello", StandardCharsets.UTF_8)
      win.editorTabs.openOrFocus(file)

      // A keystroke on the file's tab marks its label — and the list rewrite
      // the mark rides keeps the selection where it was.
      win.editorTabs.active.get.text = "hello world"
      win.editorTabs.strip.tabs shouldBe Seq("Untitled", s"● ${file.getFileName}")
      win.editorTabs.strip.selectedIndex shouldBe 1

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

  it should "preserve and transfer live editors when their window closes" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      val w2 = app.openWindow()
      val file = Files.createTempFile("aide-close-transfer", ".txt")
      Files.writeString(file, "initial", StandardCharsets.UTF_8)
      val editor = w1.editorTabs.openOrFocus(file)
      editor.text = "dirty transfer"

      w1.close()

      app.windows shouldBe Seq(w2)
      w2.editorTabs.editors should contain (editor)
      w2.editorTabs.active shouldBe Some(editor)
      editor.window shouldBe w2
      editor.text shouldBe "dirty transfer"
      editor.isDirty shouldBe true

  it should "tear a panel or editor off into a dedicated window" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val source = app.openWindow()
      val file = Files.createTempFile("aide-tearoff", ".txt")
      Files.writeString(file, "initial", StandardCharsets.UTF_8)
      val editor = source.editorTabs.openOrFocus(file)
      editor.text = "dirty tearoff"

      val editorWindow = app.tearOffSurface(app.editorDragPayload(editor)).get
      editorWindow.editorTabs.active shouldBe Some(editor)
      editorWindow.rightPane.isVisible shouldBe true
      editor.text shouldBe "dirty tearoff"
      editor.isDirty shouldBe true

      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      val panelWindow = app.tearOffSurface(output.surfaceId).get
      panelWindow.rightPane.isVisible shouldBe false
      output.window shouldBe Some(panelWindow)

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

  it should "detach a panel into a window of its own from its context menu" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()

      // Every placed panel offers Detach, even with no other window to move
      // to.
      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      val menu = output.content.get.contextMenu.get
      menu.items.map(_.title) should contain ("Detach")

      // Activating Detach opens a new window and moves the panel into it.
      val detachItem = menu.items.find(_.title == "Detach").get
      Ui.simulateMenuItemClick(detachItem.asInstanceOf[osui.ui.MenuItem])

      app.windows should have length 2
      val w2 = app.windows.last
      output.window shouldBe Some(w2)
      w2.rightPane.isVisible shouldBe false
      w2.editorTabs.count shouldBe 0
      w2.leftPane.bounds.width should be > 900
      w1.panelStack.children should not contain (output.content.get)
      w2.panelStack.children should contain (output.content.get)

  it should "move a panel when its drag is dropped on another window" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      val w2 = app.openWindow()

      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      output.window shouldBe Some(w1)

      // The drop carries the panel's id — what a drag started on the strip
      // writes onto the drag pasteboard.
      val (x, y) = w2.paneCenter(w2.panes.head)
      Ui.simulateWindowDrop(w2.window, IdeApp.OutputPanelId, x, y)

      output.window shouldBe Some(w2)
      w1.panelStack.children should not contain (output.content.get)
      w2.panelStack.children should contain (output.content.get)

  it should "move an editor tab dropped on a panel-only window" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val source = app.openWindow()
      val file = Files.createTempFile("aide-move-tab", ".txt")
      Files.writeString(file, "initial", StandardCharsets.UTF_8)
      val editor = source.editorTabs.openOrFocus(file)
      editor.text = "unsaved edit"
      source.editorTabs.strip.dragPayloads should contain (app.editorDragPayload(editor))

      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      app.detachPanel(output)
      val target = app.windows.last
      target.rightPane.isVisible shouldBe false

      Ui.simulateWindowDrop(target.window, app.editorDragPayload(editor))

      editor.window shouldBe target
      editor.text shouldBe "unsaved edit"
      editor.isDirty shouldBe true
      source.editorTabs.editors should not contain editor
      target.editorTabs.active shouldBe Some(editor)
      target.rightPane.isVisible shouldBe true
      target.editorTabs.stack.children should contain (editor.textArea)
      target.window.children should contain (editor.popup)
      target.editorTabs.strip.dragPayloads should contain (app.editorDragPayload(editor))

  it should "move a whole editor view when its view tab is dropped on another window" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val source = app.openWindow()
      val firstFile = Files.createTempFile("aide-move-editor-group-1", ".txt")
      val secondFile = Files.createTempFile("aide-move-editor-group-2", ".txt")
      Files.writeString(firstFile, "one", StandardCharsets.UTF_8)
      Files.writeString(secondFile, "two", StandardCharsets.UTF_8)
      val tabs = source.editorTabs
      val firstEditor = tabs.openOrFocus(firstFile)
      val secondEditor = tabs.openOrFocus(secondFile)
      tabs.editors should have length 3 // Includes the window's initial untitled tab.
      val editorsBefore = tabs.editors
      val editorPane = tabs.pane
      editorPane.viewTabStrip.isVisible shouldBe true
      editorPane.viewTabStrip.tabs should contain ("Editor")
      editorPane.viewTabStrip.dragPayloads should contain (tabs.surfaceId)

      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      val target = app.detachPanel(output)
      Ui.simulateWindowDrop(target.window, tabs.surfaceId)

      tabs.editors shouldBe empty
      tabs.pane.editorTabs shouldBe empty
      tabs.pane.viewTabStrip.isVisible shouldBe false
      target.editorTabs.editors shouldBe editorsBefore
      target.editorTabs.editors should contain allOf (firstEditor, secondEditor)
      target.editorTabs.count shouldBe 3
      firstEditor.window shouldBe target
      secondEditor.window shouldBe target
      target.editorTabs.active shouldBe Some(secondEditor)
      target.rightPane.isVisible shouldBe true

  it should "tear off the entire editor view with all its tabs" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val source = app.openWindow()
      val tabs = source.editorTabs
      val file = Files.createTempFile("aide-tearoff-editor-group", ".txt")
      Files.writeString(file, "content", StandardCharsets.UTF_8)
      val editor = tabs.openOrFocus(file)
      val count = tabs.count

      val target = app.tearOffSurface(tabs.surfaceId).get

      tabs.editors shouldBe empty
      tabs.pane.editorTabs shouldBe empty
      target.editorTabs.count shouldBe count
      target.editorTabs.editors should contain (editor)
      editor.window shouldBe target

  it should "ignore a window drop it cannot resolve" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      val w2 = app.openWindow()

      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get

      // An unknown payload names no panel: nothing moves.
      Ui.simulateWindowDrop(w2.window, "no.such.panel")
      output.window shouldBe Some(w1)

      // An empty payload (what the placeholder's strip carries) names
      // nothing: nothing moves.
      Ui.simulateWindowDrop(w2.window, "")
      output.window shouldBe Some(w1)
      Ui.simulateWindowDrop(w2.window, s"${IdeApp.TabPayloadPrefix}invalid")
      output.window shouldBe Some(w1)

      // A drop on the window the panel already lives in is a no-op.
      val (x, y) = w1.paneCenter(output.pane.get)
      Ui.simulateWindowDrop(w1.window, IdeApp.OutputPanelId, x, y)
      output.window shouldBe Some(w1)
      w1.panelStack.children should contain (output.content.get)

  it should "provide draggable tabs for every panel in each window" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      val extra = new IdePanel("extra-panel", "Extra", stack =>
        osui.ui.Label.create("extra", stack, IdeWindow.PanelArea)
      )
      app.registerPanel(extra)

      w1.panelTabs.tabs shouldBe Seq("Output", "Extra")
      w1.panelTabs.dragPayloads shouldBe Seq(IdeApp.OutputPanelId, "extra-panel")
      app.selectPanel(w1, 0)
      w1.panelStack.children(w1.panelStack.selectedIndex) shouldBe
        app.panels.find(_.id == IdeApp.OutputPanelId).get.content.get

      // Moving a panel refreshes the tabs and keeps a remaining card selected.
      val w2 = app.openWindow()
      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      app.movePanel(output, w2)

      w2.panelTabs.tabs should contain ("Output")
      w2.panelTabs.dragPayloads should contain (IdeApp.OutputPanelId)
      w1.panelTabs.tabs shouldBe Seq("Extra")
      w1.panelStack.selectedIndex should be >= 0

  it should "re-tile the layout when the window resizes" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()
      val initialDockWidth = win.leftPane.bounds.width
      val initialEditorBounds = editorOf(win).textArea.bounds

      win.window.setBounds(osui.common.Rectangle(0, 0, 1200, 800))

      // The split fills the window and follows its resize ...
      win.split.bounds shouldBe osui.common.Rectangle(0, 0, 1200, 800)
      // ... both panes follow it, keeping the dock width and giving the
      // remaining space to the editor ...
      win.leftPane.bounds.width shouldBe initialDockWidth
      win.leftPane.bounds.width shouldBe win.dividerPosition
      win.leftPane.bounds.height shouldBe 800
      win.rightPane.bounds.width should be > initialEditorBounds.width
      win.rightPane.bounds.height shouldBe 800 - IdeWindow.StripHeight
      // ... the panel stack and panel tabs follow the left pane ...
      win.panelStack.bounds.width shouldBe win.leftPane.bounds.width
      win.panelStack.bounds.height shouldBe 800 - 2 * IdeWindow.StripHeight
      win.panelTabs.bounds.width shouldBe win.leftPane.bounds.width
      // ... and the tabs stay pinned to the pane's top edge.
      win.panelTabs.bounds.height shouldBe IdeWindow.StripHeight
      win.panelTabs.bounds.y shouldBe
        win.leftPane.bounds.height - 2 * IdeWindow.StripHeight
      // The editor stack and its active text area fill the space below the
      // editor tab strip and the draggable Editor view header.
      win.editorTabs.strip.bounds.width shouldBe win.rightPane.bounds.width
      win.editorTabs.strip.bounds.y shouldBe
        win.rightPane.bounds.height - IdeWindow.TabHeight
      win.editorTabs.stack.bounds.width shouldBe win.rightPane.bounds.width
      win.editorTabs.stack.bounds.height shouldBe
        win.rightPane.bounds.height - IdeWindow.TabHeight
      editorOf(win).textArea.bounds.width should be > initialEditorBounds.width
      editorOf(win).textArea.bounds.height should be > initialEditorBounds.height

  it should "re-tile the panes when the divider moves" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()

      // Dragging the divider re-tiles: the left pane (and with it the stack
      // and the panel tabs) takes the new position, the editor pane the rest.
      win.split.dividerPosition = 350

      win.dividerPosition shouldBe 350
      win.leftPane.bounds.width shouldBe 350
      win.panelStack.bounds.width shouldBe 350
      win.panelStack.bounds.height shouldBe
        IdeWindow.WindowHeight - 2 * IdeWindow.StripHeight
      win.panelTabs.bounds.width shouldBe 350
      win.panelTabs.bounds.y shouldBe
        IdeWindow.WindowHeight - 2 * IdeWindow.StripHeight

      // The right pane follows the divider too: the tab strip takes the new
      // width and stays pinned to the pane's top edge, the stack of cards the
      // height left below it.
      win.editorTabs.strip.bounds.width shouldBe win.rightPane.bounds.width
      win.editorTabs.strip.bounds.y shouldBe
        IdeWindow.WindowHeight - IdeWindow.StripHeight - IdeWindow.TabHeight
      win.editorTabs.stack.bounds.width shouldBe win.rightPane.bounds.width
      win.editorTabs.stack.bounds.height shouldBe
        IdeWindow.WindowHeight - IdeWindow.StripHeight - IdeWindow.TabHeight

  // --- theming -----------------------------------------------------------------

  /** A settable stand-in for the settings backend: values under dotted keys
    * and a change listener fired on every write, so a test can drive the
    * theme auto-reload the way an edit of `settings.yaml` does. */
  private final class TestSettings extends Settings:
    private var values: Map[String, String] = Map.empty
    private val listeners = mutable.LinkedHashMap.empty[Long, () => Unit]
    private val subCounter = new AtomicLong(0L)

    override def get(key: String): Option[String] = synchronized(values.get(key))
    override def keys: Set[String] = synchronized(values.keySet)

    /** Write a value and fire the change listeners, as a store does on a
      * reload of a user-edited file. */
    override def set(key: String, value: String): Unit = synchronized:
      if values.get(key) != Some(value) then
        values = values.updated(key, value)
        listeners.values.toSeq.foreach(_())

    override def onChange(listener: () => Unit): Subscription = synchronized:
      val sub = Subscription(subCounter.incrementAndGet())
      listeners(sub.handle) = listener
      sub

    override def offChange(sub: Subscription): Unit = synchronized:
      listeners.remove(sub.handle)

  /** The components cross the JNI boundary and back through sRGB, so they are
    * compared within a small tolerance rather than exactly. */
  private def close(a: Double, b: Double): Boolean = math.abs(a - b) < 0.001

  /** Assert the area draws with `bg` / `fg`. */
  private def assertPalette(area: TextArea, bg: Rgb, fg: Rgb): Unit =
    close(area.backgroundColor.red, bg.red) shouldBe true
    close(area.backgroundColor.green, bg.green) shouldBe true
    close(area.backgroundColor.blue, bg.blue) shouldBe true
    close(area.foregroundColor.red, fg.red) shouldBe true
    close(area.foregroundColor.green, fg.green) shouldBe true
    close(area.foregroundColor.blue, fg.blue) shouldBe true

  /** Assert the editor tab header draws with `bg` / `fg`. */
  private def assertTabPalette(win: IdeWindow, bg: Rgb, fg: Rgb): Unit =
    val (actualBg, actualFg) = win.editorTabs.strip.palette
    close(actualBg.red, bg.red) shouldBe true
    close(actualBg.green, bg.green) shouldBe true
    close(actualBg.blue, bg.blue) shouldBe true
    close(actualFg.red, fg.red) shouldBe true
    close(actualFg.green, fg.green) shouldBe true
    close(actualFg.blue, fg.blue) shouldBe true

  private def hasTabPalette(win: IdeWindow, bg: Rgb, fg: Rgb): Boolean =
    val (actualBg, actualFg) = win.editorTabs.strip.palette
    close(actualBg.red, bg.red) &&
    close(actualBg.green, bg.green) &&
    close(actualBg.blue, bg.blue) &&
    close(actualFg.red, fg.red) &&
    close(actualFg.green, fg.green) &&
    close(actualFg.blue, fg.blue)

  /** Poll `cond` until it holds or a deadline passes. A re-skin driven
    * through the settings listener runs on the host's theme thread, so a test
    * that drives it has to wait for it to land. */
  private def waitFor(what: String)(cond: => Boolean): Unit =
    val deadline = System.currentTimeMillis() + 10000
    while !cond do
      if System.currentTimeMillis() > deadline then
        throw new AssertionError(s"Timed out waiting for $what")
      Thread.sleep(20)

  "IdeApp themes" should "skin a new window with the theme the settings name" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val settings = new TestSettings
      settings.set("theme", "dark")
      app.registerSettings(settings)
      app.activeTheme.id shouldBe "dark"

      val win = app.openWindow()
      win.window.appearance shouldBe Appearance.Dark
      assertPalette(editorOf(win).textArea, Theme.Dark.background, Theme.Dark.foreground)
      assertTabPalette(win, Theme.Dark.background, Theme.Dark.foreground)

  it should "re-skin the open windows when the theme key changes" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val settings = new TestSettings
      settings.set("theme", "light")
      app.registerSettings(settings)
      val w1 = app.openWindow()
      val w2 = app.openWindow()
      w1.window.appearance shouldBe Appearance.Light
      w2.window.appearance shouldBe Appearance.Light

      // The user flips the key — the store's change fires and the host
      // re-skins every window without a restart.
      settings.set("theme", "dark")
      waitFor("both windows re-skinned") {
        w1.window.appearance == Appearance.Dark &&
        w2.window.appearance == Appearance.Dark &&
        hasTabPalette(w1, Theme.Dark.background, Theme.Dark.foreground) &&
        hasTabPalette(w2, Theme.Dark.background, Theme.Dark.foreground)
      }
      assertPalette(editorOf(w1).textArea, Theme.Dark.background, Theme.Dark.foreground)
      assertPalette(editorOf(w2).textArea, Theme.Dark.background, Theme.Dark.foreground)
      assertTabPalette(w1, Theme.Dark.background, Theme.Dark.foreground)
      assertTabPalette(w2, Theme.Dark.background, Theme.Dark.foreground)

  it should "skin a window opened after a theme change with the theme in force" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val settings = new TestSettings
      settings.set("theme", "light")
      app.registerSettings(settings)
      val w1 = app.openWindow()

      settings.set("theme", "dark")
      waitFor("the dark theme applied") {
        w1.window.appearance == Appearance.Dark &&
        hasTabPalette(w1, Theme.Dark.background, Theme.Dark.foreground)
      }

      // A window opened afterwards inherits the theme in force.
      val w2 = app.openWindow()
      w2.window.appearance shouldBe Appearance.Dark
      assertPalette(editorOf(w2).textArea, Theme.Dark.background, Theme.Dark.foreground)
      assertTabPalette(w2, Theme.Dark.background, Theme.Dark.foreground)

      // A tab opened afterwards takes the palette too — the host skins a tab
      // opened mid-session with the theme in force, not the default surface.
      val file = Files.createTempFile("aide-skin", ".txt")
      Files.writeString(file, "hello", StandardCharsets.UTF_8)
      app.openFile(file)
      assertPalette(editorOf(w2).textArea, Theme.Dark.background, Theme.Dark.foreground)

  it should "fall back to the system theme for a key no theme carries" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val settings = new TestSettings
      settings.set("theme", "no-such-theme")
      app.registerSettings(settings)
      app.activeTheme shouldBe Theme.System

      // A blank key falls back too.
      settings.set("theme", "   ")
      app.activeTheme shouldBe Theme.System

      // The system theme does not force the window: it follows the OS, which
      // resolves to one of the two appearances, and the editor draws with one
      // of the two built-in pairs.
      val win = app.openWindow()
      win.window.appearance should (be (Appearance.Light) or be (Appearance.Dark))
      val bg = editorOf(win).textArea.backgroundColor
      val light = Theme.Light.background
      val dark = Theme.darkBackground
      val isPair = (c: Rgb, p: Rgb) =>
        close(c.red, p.red) && close(c.green, p.green) && close(c.blue, p.blue)
      (isPair(bg, light) || isPair(bg, dark)) shouldBe true

  it should "buffer reports made while no window is open" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val w1 = app.openWindow()
      w1.close()

      // The output area died with the window: a report made now must not
      // write to the disposed surface — it waits in the buffer.
      app.reportInfo("while no window")

      // The next window rebuilds the area and flushes what was reported.
      val w2 = app.openWindow()
      val output = app.panels.find(_.id == IdeApp.OutputPanelId).get
      val area = output.content.get.asInstanceOf[TextArea]
      area.text should include("while no window")

  // --- themes menu -----------------------------------------------------------------

  /** The radio items the Themes submenu lists, in menu order. */
  private def themeItemsOf(app: IdeApp): Seq[RadioMenuItem] =
    app.themesMenu.get.items.collect { case r: RadioMenuItem => r }

  /** The titles of the items the group currently marks. */
  private def markedThemes(app: IdeApp): Seq[String] =
    themeItemsOf(app).filter(_.selected).map(_.title)

  private def newThemeMenuItemOf(app: IdeApp): MenuItem =
    app.themesMenu.get.items.collectFirst {
      case item: MenuItem if item.title == IdeApp.NewThemeTitle => item
    }.get

  private def dialogTextField(dialog: Dialog): TextField =
    dialog.children.collectFirst { case field: TextField => field }.get

  private def dialogButton(dialog: Dialog, title: String): Button =
    dialog.children.collectFirst {
      case button: Button if button.text == title => button
    }.get

  "Themes menu" should "list the built-ins under View with the active one marked" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.menu("View") shouldBe defined
      app.themesMenu shouldBe defined

      // The built-ins are listed, in menu order, and with no `theme` key yet
      // the system theme is the one in force — and the one marked.
      themeItemsOf(app).map(_.title) shouldBe Seq("System", "Light", "Dark")
      markedThemes(app) shouldBe Seq("System")
      app.themesMenu.get.items.last.title shouldBe IdeApp.NewThemeTitle

  it should "report empty names and missing theme stores in the creation dialog" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.openWindow()

      Ui.simulateMenuItemClick(newThemeMenuItemOf(app))
      val dialog = app.themeCreationDialog.get
      dialog.isVisible shouldBe true

      Ui.simulateTextFieldEdit(dialogTextField(dialog), "  ")
      Ui.simulateClick(dialogButton(dialog, IdeApp.NewThemeCreateTitle))
      val output =
        app.panels.find(_.id == IdeApp.OutputPanelId).get.content.get.asInstanceOf[TextArea]
      output.text should include("theme creation: the name is empty")
      dialog.isVisible shouldBe true

      Ui.simulateTextFieldEdit(dialogTextField(dialog), "Ocean")
      Ui.simulateClick(dialogButton(dialog, IdeApp.NewThemeCreateTitle))
      output.text should include("theme creation: no theme store is registered")
      dialog.isVisible shouldBe true

      Ui.simulateClick(dialogButton(dialog, IdeApp.NewThemeCancelTitle))
      app.themeCreationDialog shouldBe empty

  it should "create a theme file, open it in a tab and refresh the menu" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val settings = new TestSettings
      settings.set("theme", "light")
      app.registerSettings(settings)

      val dir = Files.createTempDirectory("aide-new-theme")
      var discovered = Seq.empty[Theme]
      var createdPath = Option.empty[Path]
      var templateUsed = Option.empty[Theme]
      var createCalls = 0
      app.registerThemeStore(new ThemeStore:
        override def themes: Seq[Theme] = discovered
        override def createTheme(displayName: String, template: Theme): Option[Path] =
          createCalls += 1
          val path = dir.resolve("ocean-blue.yaml")
          Files.writeString(path, "displayName: Ocean Blue\n", StandardCharsets.UTF_8)
          discovered :+= Theme(
            "ocean-blue",
            displayName,
            template.appearance,
            template.background,
            template.foreground
          )
          templateUsed = Some(template)
          createdPath = Some(path)
          Some(path)
      )
      val win = app.openWindow()

      Ui.simulateMenuItemClick(newThemeMenuItemOf(app))
      val dialog = app.themeCreationDialog.get
      Ui.simulateClick(dialogButton(dialog, IdeApp.NewThemeCreateTitle))
      createCalls shouldBe 0
      dialog.isVisible shouldBe true
      Ui.simulateTextFieldEdit(dialogTextField(dialog), "Ocean Blue")
      Ui.simulateClick(dialogButton(dialog, IdeApp.NewThemeCreateTitle))

      createdPath shouldBe defined
      Files.exists(createdPath.get) shouldBe true
      templateUsed shouldBe Some(Theme.Light)
      win.editorTabs.active.flatMap(_.path) shouldBe createdPath
      win.editorTabs.active.map(_.text) shouldBe Some("displayName: Ocean Blue\n")
      themeItemsOf(app).map(_.title) should contain ("Ocean Blue")
      app.themesMenu.get.items.count(_.title == IdeApp.NewThemeTitle) shouldBe 1
      app.settings.get("theme") shouldBe Some("light")
      app.themeCreationDialog shouldBe empty

  it should "write the key and re-skin the windows when one is picked" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      val win = app.openWindow()

      // No settings backend: the in-memory default carries the choice, and
      // the pick rides the same theme path a file edit does.
      val dark = themeItemsOf(app).find(_.title == "Dark").get
      Ui.simulateMenuSelect(dark)

      app.settings.get("theme") shouldBe Some("dark")

      // The re-skin runs on the host's theme thread: wait for it to land.
      waitFor("the window re-skinned") { win.window.appearance == Appearance.Dark }
      assertPalette(editorOf(win).textArea, Theme.Dark.background, Theme.Dark.foreground)

      // The mark moved with the theme.
      markedThemes(app) shouldBe Seq("Dark")

  it should "list a theme store's themes, a store theme replacing its built-in" in:
    startApp()
    onUi:
      val app = IdeApp.boot()

      // A user file customising the dark built-in, plus a theme of its own.
      val custom = Theme(
        "dark",
        "Dark (custom)",
        Appearance.Dark,
        Rgb(0.10, 0.10, 0.10, 1.0),
        Rgb(0.85, 0.85, 0.85, 1.0)
      )
      val ocean = Theme(
        "ocean",
        "Ocean",
        Appearance.Light,
        Rgb(0.95, 0.98, 1.00, 1.0),
        Rgb(0.05, 0.10, 0.20, 1.0)
      )
      app.registerThemeStore(new ThemeStore:
        override def themes: Seq[Theme] = Seq(custom, ocean))

      // The built-ins keep their order; the store's dark replaces the
      // built-in of the same id, and the extra theme follows.
      themeItemsOf(app).map(_.title) shouldBe
        Seq("System", "Light", "Dark (custom)", "Ocean")

      // With no `theme` key the system theme is still the one in force.
      markedThemes(app) shouldBe Seq("System")
