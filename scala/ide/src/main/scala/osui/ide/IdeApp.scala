package osui.ide

import osui.common.Appearance
import osui.common.Rectangle
import osui.common.Rgb
import osui.common.SplitOrientation
import osui.common.Subscription
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiMenu
import osui.common.UiMenuBar
import osui.common.UiMenuItem
import osui.common.UiMenuRadioGroup
import osui.common.UiRadioMenuItem
import osui.ui.Alert
import osui.ui.Button
import osui.ui.ContextMenu
import osui.ui.Dialog
import osui.ui.Label
import osui.ui.Menu
import osui.ui.MenuBar
import osui.ui.MenuItem
import osui.ui.TextArea
import osui.ui.TextField
import osui.ui.Ui
import osui.ui.Window

import java.nio.file.Path
import java.nio.file.Paths
import java.util.ServiceLoader
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.Try
import scala.util.control.NonFatal

/**
 * The AIDE host — the core's implementation of [[IdeHost]]: the menu bar with
 * the File and Edit menus, the command registry, the window manager (multiple
 * windows, panels moved between them), project management, the editor-file
 * type registry, output panel and shared problem registry plugins report to.
 *
 * Boot is [[IdeApp.boot]]: build the menus, install the command defaults,
 * register the Output panel, then discover plugins with `ServiceLoader` and
 * load each in classpath order. A plugin that throws on load is reported to
 * the output panel and skipped — the IDE carries on without it. The launcher
 * (`osui.ide.Aide`) boots the host, opens the first window and runs the event
 * loop; [[shutdown]] unloads the plugins in reverse load order once the loop
 * has returned.
 *
 * Threading: boot and the menu/chooser callbacks run on the thread the UI was
 * started on; a plugin may call the host from any thread (its own timers
 * included) — every piece of mutable state is guarded by the host's monitor,
 * and the native calls marshal themselves to the main queue.
 */
final class IdeApp private[ide] () extends IdeHost:

  // --- menus ---------------------------------------------------------------

  private val bar: MenuBar = MenuBar.create()
  private val coreMenus = mutable.LinkedHashMap.empty[String, Menu]
  private var windowMenu: Option[Menu] = None
  private var windowMenuItems = Seq.empty[UiMenuItem]
  private val viewProviders = mutable.LinkedHashMap.empty[String, IdeViewProvider]
  private var viewMenuItems = Seq.empty[UiMenuItem]

  // --- commands --------------------------------------------------------------

  private val registry = new CommandRegistry()

  // --- windows ---------------------------------------------------------------

  private val windowList = mutable.ArrayBuffer.empty[IdeWindow]
  private var activatedWindowRef: Option[IdeWindow] = None
  private var windowCounter = 0L

  // --- project ---------------------------------------------------------------

  private var projectPath: Option[Path] = None
  private val projectListeners = mutable.ArrayBuffer.empty[Option[Path] => Unit]

  // --- settings ----------------------------------------------------------------

  private var settingsRef: Settings = new MemorySettings()

  /** The change subscription on the settings backend in force, so replacing
    * the backend drops the old one's listener. */
  private var settingsSub: Option[Subscription] = None

  // --- themes ------------------------------------------------------------------

  /** The plugin-supplied source of user themes, until one registers. */
  private var themeStoreRef: Option[ThemeStore] = None

  /** The Themes submenu under View, once built. */
  private var themeMenu: Option[UiMenu] = None

  /** The radio group hosting the theme items — rebuilt with the list. */
  private var themeGroup: Option[UiMenuRadioGroup] = None

  /** Theme id → its radio item, for marking the active one. */
  private var themeItems: Map[String, UiRadioMenuItem] = Map.empty

  /** Theme ids in the radio group's item order. */
  private var themeIds = Seq.empty[String]

  /** The separator and action that follow the theme radio items. */
  private var themeSeparator: Option[UiMenuItem] = None
  private var newThemeItem: Option[UiMenuItem] = None

  /** The open modeless theme creation dialog, if one is showing. */
  private var themeCreationDialogRef: Option[Dialog] = None

  /** The thread theme re-skins run on. The settings listener fires on the
    * store's timer thread — under the store's own lock — so a re-skin that
    * made native calls there could deadlock the main thread (which marshals
    * onto that queue) while it waits on the store's lock; the hand-off keeps
    * the two apart. One thread, so re-skins never interleave. */
  private val themeApplier = Executors.newSingleThreadExecutor(new ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-theme")
      t.setDaemon(true)
      t
  )

  // --- editor framework ----------------------------------------------------------

  /** File extension (normalised: lower-case, no dot) → editor configuration. */
  private val fileEditorConfigs = mutable.HashMap.empty[String, EditorConfig]

  // --- panels ----------------------------------------------------------------------

  private val panelList = mutable.ArrayBuffer.empty[IdePanel]

  // --- dockable surfaces -----------------------------------------------------------

  /** The host's stable surface registry used by drag payload and layout routing. */
  private[ide] val surfaceRegistry = new DockableSurfaceRegistry

  override def dockableSurfaces: DockableSurfaceRegistry = surfaceRegistry

  // --- output ------------------------------------------------------------------------

  /** Lines reported before the output panel has content, flushed on docking. */
  private val outputBuffer = mutable.ArrayBuffer.empty[String]
  private var outputArea: Option[TextArea] = None

  /** Problems grouped by reporting plugin and document identity. */
  private val problemBuckets = mutable.LinkedHashMap.empty[(String, String), Seq[IdeProblem]]
  private val problemHandlers = mutable.LinkedHashMap.empty[String, ProblemHandler]
  private val problemListeners = mutable.LinkedHashMap.empty[Long, Seq[IdeProblem] => Unit]
  private val problemLock = new Object
  private var problemListenerId = 0L
  private var reportedProblemId = 0L

  // --- plugins -------------------------------------------------------------------------

  private val loadedPlugins = mutable.ArrayBuffer.empty[IdePlugin]

  // --- boot ---------------------------------------------------------------------------

  // The theme watch starts on the in-memory default: a theme picked from the
  // menu re-skins the IDE whether or not a settings backend ever registers.
  settingsSub = Some(settingsRef.onChange(() => themeChanged()))

  // The order matters: the registry holds the defaults before the menus attach
  // their items (so every item picks its key equivalent up), and the plugins
  // load last, against a host that already has its menus, commands and output
  // panel.
  registerCommands()
  registry.setDefaults(IdeApp.DefaultBindings)
  buildMenus()
  registerBuiltInViews()
  registerPanel(outputPanel)
  loadPlugins()

  // --- menus (IdeHost) ---------------------------------------------------------------

  override def menuBar: UiMenuBar = bar

  override def menu(title: String): Option[UiMenu] = synchronized(coreMenus.get(title))

  override def registerView(provider: IdeViewProvider): Unit =
    if provider == null || provider.id == null || provider.id.trim.isEmpty then
      reportError("view registration: provider id must not be empty")
    else
      val added = synchronized:
        if viewProviders.contains(provider.id) then false
        else
          viewProviders += provider.id -> provider
          true
      if added then rebuildViewsMenu()
      else reportError(s"view registration: duplicate provider id '${provider.id}'")

  private def registerBuiltInViews(): Unit =
    registerView(new IdeViewProvider:
      override def id: String = IdeApp.EditorViewId
      override def title: String = IdeApp.EditorViewTitle
      override def open(host: IdeHost, window: IdeWindow): Unit =
        val editor = window.editorTabsForActivePane.openNew()
        skinTab(window, editor)
    )

  private def rebuildViewsMenu(): Unit =
    val (menu, providers, oldItems) = synchronized:
      (coreMenus.get("View"), viewProviders.values.toSeq, viewMenuItems)
    menu.foreach: current =>
      oldItems.foreach(current.removeItem)
      val items = providers.map: provider =>
        val item = current.addItem(provider.title)
        item.onAction: _ =>
          val window = activeWindow.getOrElse(openWindow())
          provider.open(this, window)
        item
      synchronized:
        viewMenuItems = items

  private def buildMenus(): Unit =
    // The application menu — the first menu in the bar. On macOS it is the
    // menu that carries the app's name; the bar renders it from the submenu's
    // title, falling back to the process name when that is empty. The item's
    // own title is the label the Scala layer reports; setting the submenu
    // title is what makes the bar read "AIDE" rather than "java".
    val app = bar.addMenu("AIDE")
    coreMenus += "AIDE" -> app
    app.setSubmenuTitle("AIDE")
    commandItem(app, "About AIDE", "app.about")
    app.addSeparator()
    commandItem(app, "Quit AIDE", "app.quit")

    val file = bar.addMenu("File")
    coreMenus += "File" -> file
    commandItem(file, "New", "file.new")
    commandItem(file, "New Window", "window.new")
    commandItem(file, "Open File…", "file.open")
    commandItem(file, "Open Project…", "project.open")
    file.addSeparator()
    commandItem(file, "Close File", "file.close")
    commandItem(file, "Save", "file.save")
    commandItem(file, "Save As…", "file.saveAs")
    file.addSeparator()
    commandItem(file, "Close Window", "window.close")

    val edit = bar.addMenu("Edit")
    coreMenus += "Edit" -> edit
    standardItem(edit, "Undo", "undo", "edit.undo")
    standardItem(edit, "Redo", "redo", "edit.redo")
    edit.addSeparator()
    standardItem(edit, "Cut", "cut", "edit.cut")
    standardItem(edit, "Copy", "copy", "edit.copy")
    standardItem(edit, "Paste", "paste", "edit.paste")
    standardItem(edit, "Select All", "selectAll", "edit.selectAll")

    val view = bar.addMenu("View")
    coreMenus += "View" -> view
    // The Themes submenu lists the themes in force, the active one marked; it
    // is re-listed whenever the theme list moves (a theme store registering,
    // say) and re-marked on every theme application.
    themeMenu = Some(view.addSubmenu("Themes"))
    rebuildThemeMenu()
    view.addSeparator()
    rebuildViewsMenu()
    view.addSeparator()
    commandItem(view, "Close All Views", "view.closeAll")

    val window = bar.addMenu("Window")
    coreMenus += "Window" -> window
    windowMenu = Some(window)
    commandItem(window, "New Empty Window", "window.newEmpty")
    window.addSeparator()
    commandItem(window, "Split Horizontally", "window.splitHorizontal")
    commandItem(window, "Split Vertically", "window.splitVertical")
    commandItem(window, "Remove Split", "window.removeSplit")
    window.addSeparator()
    rebuildWindowMenu()

  /**
   * A File-menu line: activating it runs the command, and the command's binding
   * (once installed) becomes the item's key equivalent.
   *
   * "New" opens a new untitled tab in the active window (a new window when
   * none is open); "New Window" keeps the multi-window route — every window
   * opens with one untitled document of its own.
   */
  private def commandItem(menu: Menu, title: String, commandId: String): MenuItem =
    val item = menu.addItem(title)
    item.onAction(_ => registry.run(commandId))
    registry.attachMenuItem(commandId, item)
    item

  /**
   * An Edit-menu line carrying a standard action: AppKit routes the shortcut
   * through the responder chain to the focused widget, so the item needs no
   * handler — only its key equivalent, which the registry drives.
   */
  private def standardItem(
      menu: Menu,
      title: String,
      action: String,
      commandId: String
  ): MenuItem =
    val item = menu.addItem(title)
    item.setStandardAction(action)
    registry.attachMenuItem(commandId, item)
    item

  // --- commands (IdeHost) ---------------------------------------------------------------

  override def commands: CommandRegistry = registry

  private def registerCommands(): Unit =
    registry.register("file.new", () =>
      activeWindow match
        case Some(win) => skinTab(win, win.editorTabsForActivePane.openNew())
        case None      => openWindow()
    )
    registry.register("window.new", () => openWindow())
    registry.register("window.newEmpty", () => openEmptyWindow())
    registry.register(
      "window.splitHorizontal",
      () => activeWindow.foreach(_.splitActive(SplitOrientation.Horizontal))
    )
    registry.register(
      "window.splitVertical",
      () => activeWindow.foreach(_.splitActive(SplitOrientation.Vertical))
    )
    registry.register("window.removeSplit", () => activeWindow.foreach(_.removeActiveSplit()))
    registry.register("file.open", () => activeWindow.foreach(_.fileChooser.showChooser()))
    registry.register(
      "project.open",
      () => activeWindow.foreach(_.folderChooser.showChooser())
    )
    registry.register("file.close", () =>
      activeWindow.foreach: win =>
        win.activeEditorTabs.foreach: tabs =>
          tabs.active.foreach: ed =>
            if !ed.isDirty || ed.confirmDiscard() then tabs.close(ed)
    )
    registry.register("file.save", () => activeEditor.foreach(_.save()))
    registry.register("file.saveAs", () =>
      activeWindow.foreach: win =>
        // An existing path pre-fills the save panel's name field.
        win.saveChooser.path =
          win.activeEditorTabs.flatMap(_.active).flatMap(_.path).map(_.toString).getOrElse("")
        win.saveChooser.showChooser()
    )
    registry.register("window.close", () => activeWindow.foreach(_.close()))
    registry.register("view.closeAll", () => closeAllViews())
    registry.register("app.quit", () => Ui.requestStop())
    registry.register("app.about", () => showAbout())
    registry.register("editor.complete", () => activeEditor.foreach(_.triggerCompletion()))

  override def registerEditorAction(
      id: String,
      keySpec: String,
      handler: FileEditor => Unit
  ): Unit =
    registry.register(id, () => activeEditor.foreach(handler))
    if keySpec != null && keySpec.trim.nonEmpty then registry.bind(id, keySpec)

  // --- windows (IdeHost) ---------------------------------------------------------------

  override def windows: Seq[IdeWindow] = synchronized(windowList.toSeq)

  override def activeWindow: Option[IdeWindow] =
    synchronized:
      val open = windowList.toSeq
      activatedWindowRef.filter(open.contains)
        .orElse(open.find(_.window.isActive))
        .orElse(open.lastOption)

  private[ide] def windowActivated(win: IdeWindow): Unit = synchronized:
    if windowList.contains(win) then activatedWindowRef = Some(win)

  override def openWindow(): IdeWindow =
    val win = createWindow()
    synchronized:
      // Dock every panel that has no window yet — the output panel, the file
      // tree, whatever plugins have registered.
      panelList.toSeq.foreach: panel =>
        if !panel.closed && panel.window.isEmpty then placePanel(panel, win, win.panes.head)
    win.open()
    windowActivated(win)
    // A new window opens with one untitled document — the empty editor every
    // window carried before the tabs.
    win.editorTabs.openNew()
    // The new window inherits the theme in force: its tabs — and the output
    // area, when the output panel docked here — take the palette. Re-skinning
    // every window is idempotent for the ones already drawn with it.
    applyTheme(activeTheme)
    win

  /** The first-run workspace: project/output left, editor center, problems below. */
  private[ide] def openDefaultWindow(): IdeWindow =
    val win = openWindow()
    val bottomPanels = synchronized(panelList.filter(_.initialPlacement == PanelPlacement.Bottom).toSeq)
    placeBottomPanels(win, bottomPanels)
    applyTheme(activeTheme)
    win

  private def placeBottomPanels(win: IdeWindow, panels: Seq[IdePanel]): Unit =
    if panels.nonEmpty then
      val editorPane = win.editorGroups.headOption.map(_.pane).getOrElse:
        val pane = win.panes.head
        win.setActivePane(pane)
        pane.ensureEditorTabs().openNew()
        pane
      win.setActivePane(editorPane)
      win.splitActive(SplitOrientation.Vertical)
      win.splitNodes.find(_.orientation == SplitOrientation.Vertical).foreach: vertical =>
        vertical.dividerPosition = (IdeWindow.WindowHeight * 2) / 3
      val bottom = win.panes.last
      panels.foreach(panel => movePanel(panel, win, bottom))
      win.setActivePane(editorPane)

  /** Open a blank destination window without default panels or an editor tab. */
  private def openEmptyWindow(): IdeWindow =
    val win = createWindow(singlePane = true)
    win.open()
    applyTheme(activeTheme)
    win

  /**
   * Create a separate panel-only window for a detached panel. Unlike
   * [[openWindow]], this does not dock unrelated panels or open an untitled
   * editor; the selected panel is the window's only surface.
   */
  private def openPanelWindow(panel: IdePanel): IdeWindow =
    val win = createWindow(singlePane = true)
    win.showPanelsOnly()
    movePanel(panel, win)
    win.open()
    applyTheme(activeTheme)
    win

  private def panelForRestore(id: String): Option[IdePanel] =
    synchronized(panelList.find(_.id == id)).orElse:
      val providers = synchronized(viewProviders.values.toSeq)
      val restored = providers.iterator
        .flatMap(_.restorePanel(this, id))
        .nextOption()
      restored.flatMap: panel =>
        if panel.id != id then
          reportError(s"view provider restored '$id' as '${panel.id}'")
          None
        else
          synchronized:
            panelList += panel
            surfaceRegistry.register(panel)
          rebuildMoveMenus()
          Some(panel)

  /** Create and register an empty window with the standard IDE chrome. */
  private def createWindow(singlePane: Boolean = false): IdeWindow =
    val win = synchronized:
      windowCounter += 1
      val title = if windowCounter == 1 then "AIDE" else s"AIDE $windowCounter"
      val w = new IdeWindow(
        Window.create(title, IdeWindow.WindowWidth, IdeWindow.WindowHeight),
        this,
        windowCounter,
        if singlePane then 1 else 2
      )
      windowList += w
      w
    rebuildMoveMenus()
    win

  override def showPanel(panel: IdePanel, win: IdeWindow): Unit =
    if !synchronized(panelList.contains(panel)) then
      reportError(s"cannot show unregistered panel '${panel.id}'")
    else
      panel.closed = false
      val target = win.activePane
      if !panel.pane.contains(target) then movePanel(panel, win, target)
      panel.content.foreach: content =>
        val stack = target.panelStack
        val index = stack.children.indexOf(content)
        if index >= 0 then stack.selectedIndex = index
      target.activatePanels()
      syncPanelTabs()

  /**
   * Rebuild the saved workspace after plugins have registered their panels.
   * Panels not present in the saved layout (for example a newly installed
   * plugin's panel) are placed in the first restored window.
   */
  private[ide] def restoreWindows(layouts: Seq[IdeApp.WindowLayout]): Unit =
    if layouts.isEmpty then
      openWindow()
    else
      def paneLayouts(node: IdeApp.WorkspaceNode): Seq[IdeApp.WorkspacePaneLayout] =
        node match
          case pane: IdeApp.WorkspacePaneLayout => Seq(pane)
          case split: IdeApp.WorkspaceSplit => split.children.flatMap(paneLayouts)

      val restored =
        layouts.map: layout =>
          val win = createWindow(singlePane = layout.workspace.isDefined || layout.panelsOnly)
          win.window.setBounds(layout.bounds)
          layout.workspace match
            case Some(workspace) =>
              val panes = win.restoreWorkspace(workspace)
              val paneStates = paneLayouts(workspace)
              require(panes.length == paneStates.length, "saved pane state does not match its split tree")
              panes.zip(paneStates).foreach: (pane, state) =>
                state.panelIds.foreach: id =>
                  panelForRestore(id) match
                    case Some(panel) => placePanel(panel, win, pane)
                    case None        => reportError(s"saved panel is unavailable: $id")
              panes.zip(paneStates).foreach: (pane, state) =>
                win.restorePaneViewState(pane, state)
              win.setActivePane(
                panes.zip(paneStates).find(_._2.active).map(_._1).getOrElse(panes.head)
              )
              win.restorePanelsOnly(layout.panelsOnly)
            case None =>
              if layout.panelsOnly then win.showPanelsOnly()
              layout.panelIds.foreach: id =>
                panelForRestore(id) match
                  case Some(panel) => placePanel(panel, win, win.panes.head)
                  case None        => reportError(s"saved panel is unavailable: $id")
              layout.tabs.foreach: tab =>
                val editor = tab.path match
                  case Some(path) =>
                    val opened = win.editorTabs.openOrFocus(Paths.get(path))
                    if opened.path.isDefined then Some(opened) else None
                  case None => Some(win.editorTabs.openNew())
                editor.foreach: ed =>
                  tab.text.foreach(ed.restoreText(_, tab.dirty))
              win.editorTabs.selectIndex(layout.selectedTab)
              if !layout.panelsOnly then win.split.dividerPosition = layout.dividerPosition
          win.open()
          win.window.setBounds(layout.bounds)
          win
      val unplaced = synchronized(panelList.filter(panel => !panel.closed && panel.window.isEmpty).toSeq)
      unplaced.filterNot(_.initialPlacement == PanelPlacement.Bottom).foreach: panel =>
        placePanel(panel, restored.head, restored.head.panes.head)
      placeBottomPanels(
        restored.head,
        unplaced.filter(_.initialPlacement == PanelPlacement.Bottom)
      )
      applyTheme(activeTheme)

  /** Reapply panels the user had closed before the saved session ended. */
  private[ide] def restoreClosedPanels(ids: Seq[String]): Unit =
    ids.distinct.foreach: id =>
      panelForRestore(id).foreach(closePanel)

  /**
   * The window closed: its panels move out before it goes away — into another
   * window when one is left, otherwise dropped (their content dies with the
   * window and the factory rebuilds it when the next window opens). The
   * native release is deferred to a helper thread: an NSWindow must not be
   * released inside its own close callback.
   */
  private[ide] def windowClosed(win: IdeWindow): Unit =
    val (target, panels) = synchronized:
      val idx = windowList.indexWhere(_ eq win)
      if idx >= 0 then windowList.remove(idx)
      if activatedWindowRef.contains(win) then activatedWindowRef = windowList.lastOption
      (windowList.toSeq.headOption, panelList.toSeq)
    // Do not hold the app monitor while taking an EditorTabs monitor. Edits
    // publish shared-document changes in the opposite order (tabs, then app).
    val editors = win.editorGroups.flatMap(_.editors)
    editors.foreach: editor =>
      win.editorTabsFor(editor).foreach(_.removeForTransfer(editor))
      target.foreach: survivor =>
        editor.relocateTo(survivor)
        survivor.editorTabsForActivePane.acceptTransfer(editor)
        skinTab(survivor, editor)
    panels.foreach: panel =>
      if panel.window.contains(win) then
        // Detach from the dying window's stack first, so the window's
        // disposal cascade does not release a panel that moved out.
        panel.pane.foreach(pane => panel.content.foreach(c => pane.panelStack.remove(c)))
        panel.window = None
        panel.pane = None
        target match
          case Some(survivor) => placePanel(panel, survivor, survivor.panes.head)
          case None =>
            // No window left to move it into: the content is detached and
            // disposed here — the factory rebuilds it when a window opens
            // again.
            panel.content.foreach: c =>
              c.dispose()
              if outputArea.exists(_ eq c) then outputArea = None
            panel.content = None
    rebuildMoveMenus()
    val disposer = new Thread(() => win.dispose()):
      setName("aide-window-dispose")
      setDaemon(true)
    disposer.start()

  // --- project (IdeHost) ---------------------------------------------------------------

  override def project: Option[Path] = synchronized(projectPath)

  override def onProjectChanged(listener: Option[Path] => Unit): Unit =
    synchronized(projectListeners += listener)

  /** Open `dir` as the project and notify the listeners. */
  private[ide] def setProject(dir: Path): Unit =
    synchronized:
      projectPath = Some(dir)
      reportInfo(s"project: $dir")
      projectListeners.toSeq.foreach(_(Some(dir)))

  /** Close the project (the listeners see `None`); the menus do not offer it
    * yet, but the host and the plugins support it. */
  private[ide] def closeProject(): Unit =
    synchronized:
      projectPath = None
      reportInfo("project closed")
      projectListeners.toSeq.foreach(_(None))

  // --- chooser callbacks (wired by IdeWindow) ----------------------------------------------

  private[ide] def fileChosen(win: IdeWindow, path: String): Unit =
    openInTab(win, Paths.get(path))

  private[ide] def projectChosen(win: IdeWindow, path: String): Unit =
    setProject(Paths.get(path))

  private[ide] def saveAsChosen(win: IdeWindow, path: String): Unit =
    win.activeEditorTabs.flatMap(_.active).foreach(_.saveAs(Paths.get(path)))

  // --- settings (IdeHost) ------------------------------------------------------------------

  override def settings: Settings = synchronized(settingsRef)

  override def registerSettings(settings: Settings): Unit =
    val theme = synchronized:
      // The old backend's listener goes with the old backend: only the one in
      // force steers the theme.
      settingsSub.foreach(s => settingsRef.offChange(s))
      settingsRef = settings
      // The theme subscription is re-installed on the new backend — its
      // auto-reload (or a menu pick) re-skins the IDE without a restart
      // whenever any value moves.
      settingsSub = Some(settings.onChange(() => themeChanged()))
      reportInfo("settings backend registered")
      // The new backend may name a different theme: re-resolve it now.
      activeTheme
    applyTheme(theme)

  // --- themes (IdeHost) ------------------------------------------------------------------

  override def themes: Seq[Theme] = synchronized(themeList)

  override def activeTheme: Theme = synchronized:
    val id = settingsRef
      .get("theme")
      .map(_.trim)
      .filter(_.nonEmpty)
      .getOrElse(Theme.System.id)
    themeList.find(_.id == id).getOrElse(Theme.System)

  override def registerThemeStore(store: ThemeStore): Unit =
    synchronized:
      themeStoreRef = Some(store)
      reportInfo("theme store registered")
    // The store's themes join the Themes menu with the active one marked.
    rebuildThemeMenu()
    // The store may carry the theme the key names (a user file customising a
    // built-in, say): re-resolve and re-skin with it.
    applyTheme(activeTheme)

  /**
   * The built-in themes followed by the store's, a store theme replacing a
   * built-in of the same id — so a user file can customise `dark` without
   * losing the rest. Built-ins keep their order; extra user themes follow in
   * discovery order. Called under the host's monitor.
   */
  private def themeList: Seq[Theme] =
    val user = themeStoreRef.toSeq.flatMap(_.themes)
    val byId = user.map(t => (t.id, t)).toMap
    val replaced = Theme.builtIns.map(t => byId.getOrElse(t.id, t))
    replaced ++ user.filterNot(t => Theme.builtIns.exists(_.id == t.id))

  /**
   * The settings changed: re-resolve the theme the key names and re-skin the
   * IDE with it. Fires on the store's timer thread, under the store's lock,
   * so the work is handed to [[themeApplier]] — a thread that holds no store
   * lock while it makes the native calls.
   */
  private def themeChanged(): Unit =
    themeApplier.execute(() =>
      try applyTheme(activeTheme)
      catch
        case t if NonFatal(t) =>
          reportError(s"could not apply the theme: ${describe(t)}")
    )

  /**
   * Re-skin every surface with `theme`: each window's appearance and every
   * tab's palette, and the output area with the palette the window hosting
   * the output panel resolves to. The highlighting is re-derived after a
   * palette is written — writing a foreground re-colours the whole document —
   * so the per-span colours end up on top of the new surface.
   */
  private def applyTheme(theme: Theme): Unit =
    windows.foreach: win =>
      win.window.appearance = theme.appearance
      val (bg, fg) = paletteFor(win, theme)
      win.panes.foreach(_.setActive(false))
      win.activePane.setActive(true)
      win.panes.foreach: pane =>
        val (paneBackground, _) = paletteFor(win, theme)
        pane.component.backgroundColor_=(paneBackground)
        pane.panelGroup.foreach(_.component.backgroundColor_=(paneBackground))
      win.editorGroups.foreach: tabs =>
        tabs.strip.setPalette(bg, fg)
        tabs.editors.foreach: ed =>
          ed.textArea.backgroundColor = bg
          ed.textArea.foregroundColor = fg
          ed.rehighlight()
    applyThemeToOutput(theme)
    // The Themes menu's mark follows the theme in force, so a change made
    // outside the menu (a settings-file edit) moves it too.
    markActiveTheme()

  /**
   * Skin a freshly opened tab with the palette the theme in force resolves to,
   * so a tab opened mid-session draws with the theme rather than the default
   * surface — the same palette [[applyTheme]] writes to the tabs it re-skins.
   */
  private def skinTab(win: IdeWindow, editor: FileEditor): Unit =
    val (bg, fg) = paletteFor(win, activeTheme)
    editor.textArea.backgroundColor = bg
    editor.textArea.foregroundColor = fg
    editor.rehighlight()

  /**
   * Open `path` in a tab of `win` and skin it with the theme in force; a file
   * that cannot be read leaves no tab behind, and nothing to skin.
   */
  private def openInTab(win: IdeWindow, path: Path): Unit =
    openInTab(win, path, win.activePane)

  private def openInTab(win: IdeWindow, path: Path, sourcePane: WorkspacePane): Unit =
    val tabs =
      win.editorGroups.find(_.hasFile(path)).getOrElse(win.nearestEditorTabs(sourcePane))
    val editor = tabs.openOrFocus(path)
    if editor.path.isDefined then skinTab(win, editor)

  /**
   * The output area takes the palette the window hosting the output panel
   * resolves to; nothing happens while the panel is undocked — its area is
   * rebuilt by the factory when a window opens, which re-skins it then.
   */
  private def applyThemeToOutput(theme: Theme): Unit =
    val host =
      synchronized(panelList.find(_.id == IdeApp.OutputPanelId).flatMap(_.window))
    host.foreach: win =>
      val (bg, fg) = paletteFor(win, theme)
      synchronized(outputArea.foreach: area =>
        area.backgroundColor = bg
        area.foregroundColor = fg
      )

  /**
   * The palette `win` draws with: the theme's own colours, except the system
   * theme, whose palette adapts to the appearance the window resolved to —
   * the dark pair when the window is dark, the light pair otherwise. The
   * window's appearance is written before this reads it back, and the native
   * call is synchronous, so the read sees the theme's own forcing.
   */
  private def paletteFor(win: IdeWindow, theme: Theme): (Rgb, Rgb) =
    if theme == Theme.System && win.window.appearance == Appearance.Dark then
      (Theme.darkBackground, Theme.darkForeground)
    else (theme.background, theme.foreground)

  private[ide] def paneHeaderPalette(win: IdeWindow, active: Boolean): (Rgb, Rgb) =
    val (background, foreground) = paletteFor(win, activeTheme)
    if !active then (background, foreground)
    else
      val amount = if (background.red + background.green + background.blue) / 3.0 > 0.5 then 0.08 else 0.14
      val activeBackground =
        if amount == 0.08 then
          Rgb(background.red * (1.0 - amount), background.green * (1.0 - amount),
            background.blue * (1.0 - amount), background.alpha)
        else
          Rgb(background.red + (1.0 - background.red) * amount,
            background.green + (1.0 - background.green) * amount,
            background.blue + (1.0 - background.blue) * amount, background.alpha)
      (activeBackground, foreground)

  private[ide] def surfacePalette(win: IdeWindow): (Rgb, Rgb) =
    paletteFor(win, activeTheme)

  // --- themes menu ------------------------------------------------------------------------

  /**
   * The Themes submenu, once built — package-visible so the specs can inspect
   * its items and drive a selection through it.
   */
  private[ide] def themesMenu: Option[UiMenu] = synchronized(themeMenu)

  /** The open New Theme dialog, package-visible for integration checks. */
  private[ide] def themeCreationDialog: Option[Dialog] =
    synchronized(themeCreationDialogRef)

  /**
   * Re-list the themes in the Themes submenu: the old members go, the themes
   * in force are added as radio items with the active one marked, and picking
   * one writes the `theme` settings key. Rebuilt when the theme list moves —
   * a theme store registering. Themes created through the menu are appended
   * without replacing the existing radio items.
   *
   * The snapshot is taken under the host's monitor; the native writes run
   * outside it — a re-list must never hold the monitor across a call that
   * marshals onto the main queue.
   */
  private def rebuildThemeMenu(): Unit =
    val snapshot = synchronized:
      (
        themeMenu,
        themeList,
        activeTheme,
        themeItems.values.toSeq,
        themeSeparator,
        newThemeItem
      )
    snapshot match
      case (Some(menu), listed, active, oldItems, oldSeparator, oldNewItem) =>
        // The previous members go first, then the themes in force.
        oldItems.foreach(menu.removeItem)
        oldSeparator.foreach(menu.removeItem)
        oldNewItem.foreach(menu.removeItem)
        val group = menu.addRadioGroup()
        val ids = listed.map(_.id)
        val items =
          listed.map(t => (t, menu.addRadioItem(t.displayName, group, t.id == active.id)))
        // Picking one writes the settings key; the backend's change fire
        // reaches the host the same way a file edit does, and the re-skin
        // rides that path — every theme change takes the one route.
        group.onSelectionChanged: evt =>
          val currentIds = synchronized(themeIds)
          if evt.selectedIndex >= 0 && evt.selectedIndex < currentIds.size then
            chooseTheme(currentIds(evt.selectedIndex))
        val separator = menu.addSeparator()
        val createItem = menu.addItem(IdeApp.NewThemeTitle)
        createItem.onAction(_ => showThemeCreationDialog())
        synchronized:
          themeGroup = Some(group)
          themeIds = ids
          themeItems = items.map((t, item) => (t.id, item)).toMap
          themeSeparator = Some(separator)
          newThemeItem = Some(createItem)
      case _ => ()

  /** Append themes added by a successful creation without replacing the menu. */
  private def appendNewThemes(): Unit =
    val snapshot = synchronized:
      (themeMenu, themeGroup, themeItems.keySet, themeList, activeTheme.id)
    snapshot match
      case (Some(menu), Some(group), existingIds, listed, activeId) =>
        val added = listed.filterNot(t => existingIds.contains(t.id))
        val newItems = added.map: theme =>
          theme.id -> menu.addRadioItem(theme.displayName, group, theme.id == activeId)
        synchronized:
          themeItems = themeItems ++ newItems
          themeIds = themeIds ++ added.map(_.id)
      case _ => ()

  private def showThemeCreationDialog(): Unit =
    val existing = synchronized(themeCreationDialogRef)
    if existing.exists(_.isVisible) then
      existing.foreach(_.open())
    else
      val dialog = Dialog.create(IdeApp.NewThemeDialogTitle, 440, 190)
      val label = Label.create(
        IdeApp.NewThemeNameLabel,
        dialog,
        Rectangle(20, 140, 400, 24)
      )
      val field = TextField.create(
        "",
        dialog,
        Rectangle(20, 100, 400, 28),
        placeholder = IdeApp.NewThemeNamePlaceholder
      )
      val create = Button.create(
        IdeApp.NewThemeCreateTitle,
        dialog,
        Rectangle(20, 28, 130, 36)
      )
      val cancel = Button.create(
        IdeApp.NewThemeCancelTitle,
        dialog,
        Rectangle(160, 28, 130, 36)
      )
      dialog.add(label)
      dialog.add(field)
      dialog.add(create)
      dialog.add(cancel)
      create.onAction(_ => createTheme(field.text, dialog))
      cancel.onAction(_ => dismissThemeCreationDialog(dialog, IdeApp.CancelCode))
      synchronized:
        themeCreationDialogRef = Some(dialog)
      dialog.open()

  private def createTheme(name: String, dialog: Dialog): Unit =
    Option(name).map(_.trim).filter(_.nonEmpty) match
      case None =>
        reportError("theme creation: the name is empty")
      case Some(displayName) =>
        synchronized(themeStoreRef) match
          case None =>
            reportError("theme creation: no theme store is registered")
          case Some(store) =>
            val created =
              try Right(store.createTheme(displayName, activeTheme))
              catch case t if NonFatal(t) => Left(t)
            created match
              case Left(error) =>
                reportError(s"theme creation failed: ${describe(error)}")
              case Right(None) =>
                reportError(s"theme creation failed for '$displayName'")
              case Right(Some(path)) =>
                dismissThemeCreationDialog(dialog, IdeApp.CreatedCode)
                appendNewThemes()
                openFile(path)

  private def dismissThemeCreationDialog(dialog: Dialog, code: Int): Unit =
    dialog.dismiss(code)
    synchronized:
      if themeCreationDialogRef.contains(dialog) then themeCreationDialogRef = None
    val disposer = new Thread(() => dialog.dispose(), "aide-theme-dialog-dispose")
    disposer.setDaemon(true)
    disposer.start()

  /**
   * The user picked a theme: write the `theme` settings key so the choice
   * survives the session. The re-skin is not done here — the backend's change
   * fire reaches [[themeChanged]], which hands the work to [[themeApplier]].
   */
  private def chooseTheme(id: String): Unit = synchronized:
    settingsRef.set("theme", id)

  /**
   * Mark the active theme in the Themes submenu — a silent selection, so the
   * group clears the other members without firing a selection event (which
   * would write the key back). The mark is resolved under the monitor; the
   * native write runs outside it.
   */
  private def markActiveTheme(): Unit =
    val mark = synchronized:
      val active = activeTheme
      themeGroup.flatMap: group =>
        themeItems.get(active.id).flatMap: item =>
          val index = group.items.indexWhere(_ eq item)
          if index >= 0 then Some((group, index)) else None
    mark match
      case Some((group, index)) => group.selectIndex(index)
      case None                 => ()

  // --- editor framework (IdeHost) -------------------------------------------------------------

  override def registerFileEditor(extension: String, config: EditorConfig): Unit =
    val ext = normalizeExtension(extension)
    if ext.nonEmpty then synchronized(fileEditorConfigs.update(ext, config))

  override def editorConfig(path: Path): Option[EditorConfig] =
    val name = Option(path.getFileName).map(_.toString).getOrElse("")
    val dot = name.lastIndexOf('.')
    if dot < 0 || dot == name.length - 1 then None
    else synchronized(fileEditorConfigs.get(name.substring(dot + 1).toLowerCase))

  override def activeEditor: Option[FileEditor] =
    activeWindow.flatMap(_.activeEditorTabs.flatMap(_.active))

  /** Find another open editor for `path`, preferring its current in-memory text. */
  private[ide] def editorForPath(path: Path, excluding: FileEditor): Option[FileEditor] =
    val key = normalizedDocumentPath(path)
    windows.iterator
      .flatMap(_.editorGroups.iterator.flatMap(_.editors.iterator))
      .find: editor =>
        (editor ne excluding) &&
          editor.path.exists(existing => normalizedDocumentPath(existing) == key)

  /** Publish a document edit to every other tab that holds the same file. */
  private[ide] def documentChanged(source: FileEditor): Unit =
    source.path.foreach: path =>
      val key = normalizedDocumentPath(path)
      val peers = windows.iterator
        .flatMap(_.editorGroups.iterator.flatMap(_.editors.iterator))
        .filter: editor =>
          (editor ne source) &&
            editor.path.exists(existing => normalizedDocumentPath(existing) == key)
        .toSeq
      peers.foreach(_.synchronizeTextFromPeer(source.text, source.isDirty))

  private def normalizedDocumentPath(path: Path): Path =
    Try(path.toRealPath()).getOrElse(Try(path.toAbsolutePath.normalize).getOrElse(path))

  override def openFile(path: Path): Unit =
    activeWindow match
      case Some(win) => openInTab(win, path)
      case None =>
        val win = openWindow()
        openInTab(win, path)
        // The fresh window's initial untitled tab steps aside: this open was
        // about the file, not a new document.
        win.activeEditorTabs.foreach(_.removeUntitled())

  override def openFile(path: Path, sourcePanel: IdePanel): Unit =
    (sourcePanel.window, sourcePanel.pane) match
      case (Some(win), Some(pane)) => openInTab(win, path, pane)
      case _                      => openFile(path)

  private def normalizeExtension(extension: String): String =
    val e = extension.trim.toLowerCase
    if e.startsWith(".") then e.substring(1) else e

  // --- panels (IdeHost) ----------------------------------------------------------------------------

  override def panels: Seq[IdePanel] = synchronized(panelList.toSeq)

  override def registerPanel(panel: IdePanel): Unit =
    synchronized:
      if !panelList.contains(panel) then
        panelList += panel
        surfaceRegistry.register(panel)
        activeWindow.foreach: win =>
          if !panel.closed && panel.window.isEmpty then placePanel(panel, win, win.panes.head)
    rebuildMoveMenus()

  /**
   * Place `panel` in a pane's panel group, building its content on first use
   * and adopting it as the group's newest card.
   */
  private[ide] def placePanel(panel: IdePanel, win: IdeWindow): Unit =
    placePanel(panel, win, win.panes.head)

  private[ide] def placePanel(panel: IdePanel, win: IdeWindow, pane: WorkspacePane): Unit =
    synchronized:
      panel.closed = false
      val stack = pane.panelStack
      val content = panel.content match
        case Some(c) => c
        case None =>
          val c = panel.factory(stack)
          panel.content = Some(c)
          c
      stack.add(content)
      // The stack does not select what it adopts; the new card is the one
      // shown, so select it explicitly.
      stack.selectedIndex = stack.children.length - 1
      panel.window = Some(win)
      panel.pane = Some(pane)
      pane.activatePanels()
    syncPanelTabs()

  private[ide] def closePanelAt(pane: WorkspacePane, index: Int): Unit =
    pane.panels.lift(index).foreach(closePanel)

  private[ide] def closePanePanels(pane: WorkspacePane): Unit =
    pane.panels.foreach(closePanel)

  private[ide] def closeEditorGroup(tabs: EditorTabs): Unit =
    val editors = tabs.editors
    if editors.filter(_.isDirty).forall(_.confirmDiscard()) then
      editors.foreach(tabs.close)
      tabs.pane.removeEditorTabs(tabs)

  private def closeAllViews(): Unit =
    val groups = windows.flatMap(_.editorGroups)
    val panels = synchronized(panelList.filterNot(_.closed).toSeq)
    val editors = groups.flatMap(_.editors)
    if editors.filter(_.isDirty).forall(_.confirmDiscard()) then
      groups.foreach: tabs =>
        tabs.editors.foreach(tabs.close)
        tabs.pane.removeEditorTabs(tabs)
      panels.foreach(closePanel)

  private def closePanel(panel: IdePanel): Unit =
    val cleanup = synchronized:
      if !panelList.contains(panel) || panel.closed then None
      else
        val source = panel.window
        val pane = panel.pane
        pane.foreach: current =>
          val stack = current.panelStack
          val removed = panel.content.map(stack.children.indexOf).getOrElse(-1)
          panel.content.foreach(stack.remove)
          if stack.children.nonEmpty && stack.selectedIndex < 0 then
            stack.selectedIndex = math.max(0, math.min(removed, stack.children.length - 1))
        panel.window = None
        panel.pane = None
        panel.closed = true
        val content = panel.content
        panel.content = None
        if content.exists(c => outputArea.exists(_ eq c)) then outputArea = None
        val onClose = panel.onClose
        panel.onClose = None
        Some((source, pane, content, onClose))
    cleanup.foreach: (source, pane, content, onClose) =>
      content.foreach(_.dispose())
      onClose.foreach(_())
      pane.foreach(_.removePanelGroupIfEmpty())
      syncPanelTabs()
      source.foreach(_.reconcileSurfacePresentation())
      rebuildMoveMenus()

  /** Move `panel` to a specific pane, preserving its content widget. */
  private[ide] def movePanel(panel: IdePanel, target: IdeWindow): Unit =
    movePanel(panel, target, target.panes.head)

  private[ide] def movePanel(
      panel: IdePanel,
      target: IdeWindow,
      targetPane: WorkspacePane
  ): Unit =
    val source = panel.window
    val sourcePane = panel.pane
    if sourcePane.contains(targetPane) then
      targetPane.activatePanels()
      return
    synchronized:
      sourcePane.foreach: oldPane =>
        val stack = oldPane.panelStack
        val selected = stack.selectedIndex
        panel.content.foreach(c => stack.remove(c))
        if stack.children.nonEmpty && stack.selectedIndex < 0 then
          stack.selectedIndex = math.max(0, math.min(selected, stack.children.length - 1))
        panel.window = None
        panel.pane = None
      placePanel(panel, target, targetPane)
    target.reconcileSurfacePresentation()
    source.foreach(_.reconcileSurfacePresentation())
    rebuildMoveMenus()

  /** Detach `panel` into a dedicated window, without moving unrelated panels. */
  private[ide] def detachPanel(panel: IdePanel): IdeWindow =
    openPanelWindow(panel)

  /**
   * Tear a transferable surface off into a dedicated window. This is also the
   * host path used when a native drag ends outside an existing IDE window.
   */
  private[ide] def tearOffSurface(payload: String): Option[IdeWindow] =
    if payload.startsWith(IdeApp.EditorGroupPayloadPrefix) then
      synchronized(surfaceRegistry.find(payload).collect { case tabs: EditorTabs => tabs })
        .map: tabs =>
          val win = createWindow(singlePane = true)
          moveEditorGroup(tabs, win, win.panes.head)
          win.open()
          applyTheme(activeTheme)
          win
    else if payload.startsWith(IdeApp.TabPayloadPrefix) then
      payload.stripPrefix(IdeApp.TabPayloadPrefix).toLongOption.flatMap: id =>
        synchronized(windows.iterator
          .flatMap(_.editorGroups.flatMap(_.editors))
          .find(_.id == id))
          .map: editor =>
            val win = createWindow(singlePane = true)
            moveEditor(editor, win)
            win.open()
            applyTheme(activeTheme)
            win
    else
      synchronized(panelList.find(_.id == payload)).map: panel =>
        detachPanel(panel)

  /**
   * A draggable surface was dropped on `win`: a panel id or a tab payload
   * identifies the existing surface to move. Unknown and empty payloads are
   * ignored.
   */
  private[ide] def panelDropped(win: IdeWindow, payload: String, x: Int, y: Int): Unit =
    val targetPane = win.paneAt(x, y)
    if payload.startsWith(IdeApp.EditorGroupPayloadPrefix) then
      synchronized(surfaceRegistry.find(payload).collect { case tabs: EditorTabs => tabs })
        .foreach(moveEditorGroup(_, win, targetPane))
    else if payload.startsWith(IdeApp.TabPayloadPrefix) then
      payload.stripPrefix(IdeApp.TabPayloadPrefix).toLongOption.foreach: id =>
        windows.iterator
          .flatMap(_.editorGroups.flatMap(_.editors))
          .find(_.id == id)
          .foreach(moveEditor(_, win, targetPane))
    else
      val panel = synchronized(panelList.find(_.id == payload))
      panel.foreach: p =>
        if !p.pane.contains(targetPane) then movePanel(p, win, targetPane)
        else targetPane.activatePanels()

  /** Move an existing editor and its widgets into a pane without reopening it. */
  private[ide] def moveEditor(editor: FileEditor, target: IdeWindow): Unit =
    moveEditor(editor, target, target.activePane)

  private[ide] def moveEditor(
      editor: FileEditor,
      target: IdeWindow,
      targetPane: WorkspacePane
  ): Unit =
    val source = editor.window
    source.editorTabsFor(editor).foreach: sourceTabs =>
      if (source ne target) || (sourceTabs.pane ne targetPane) then
        if sourceTabs.removeForTransfer(editor) then
          editor.relocateTo(target)
          targetPane.ensureEditorTabs().acceptTransfer(editor)
          skinTab(target, editor)
          rebuildMoveMenus()

  /** Move every tab in an editor view as one draggable surface. */
  private[ide] def moveEditorGroup(
      sourceTabs: EditorTabs,
      target: IdeWindow,
      targetPane: WorkspacePane
  ): Unit =
    if (sourceTabs.pane ne targetPane) then
      val editors = sourceTabs.editors
      if editors.nonEmpty then
        val destination = targetPane.ensureEditorTabs()
        editors.foreach: editor =>
          if sourceTabs.removeForTransfer(editor) then
            editor.relocateTo(target)
            destination.acceptTransfer(editor)
            skinTab(target, editor)
        sourceTabs.pane.removeEditorTabs(sourceTabs)
        if sourceTabs.pane.selectedView.isEmpty then
          sourceTabs.pane.viewTabStrip.setVisible(false)
        target.reconcileSurfacePresentation()
        sourceTabs.window.reconcileSurfacePresentation()
        rebuildMoveMenus()

  /** The window-drop payload that identifies an open editor tab. */
  private[ide] def editorDragPayload(editor: FileEditor): String =
    s"${IdeApp.TabPayloadPrefix}${editor.id}"

  /** Select a panel tab in the pane the user picked. */
  private[ide] def selectPanel(win: IdeWindow, index: Int): Unit =
    selectPanel(win, win.panes.head, index)

  private[ide] def selectPanel(win: IdeWindow, pane: WorkspacePane, index: Int): Unit =
    val tabs = pane.panelTabs
    val stack = pane.panelStack
    val id = tabs.dragPayloads.lift(index)
    id.flatMap(id => synchronized(panelList.find(_.id == id))).foreach: panel =>
      panel.content.foreach: content =>
        val cardIndex = stack.children.indexOf(content)
        if cardIndex >= 0 then stack.selectedIndex = cardIndex
    pane.activatePanels()

  /**
   * Keep each panel tab aligned with its stack card. Every tab carries the
   * stable panel id, so any panel can be dragged independently of selection.
   */
  private[ide] def syncPanelTabs(): Unit =
    windows.foreach: win =>
      win.panes.foreach: pane =>
        pane.panelGroup.foreach: group =>
          val children = group.stack.children
          val (docked, selectedId) = synchronized:
            val byContent = panelList
              .filter(_.pane.contains(pane))
              .flatMap(panel => panel.content.map(_ -> panel))
              .toMap
            val ordered = children.flatMap(byContent.get)
            val selected =
              group.stack.selectedIndex match
                case i if i >= 0 && i < children.length =>
                  byContent.get(children(i)).map(_.surfaceId)
                case _ => None
            (ordered, selected)
          val labels = docked.map(_.title)
          if !labels.sameElements(group.panelTabs.tabs) then group.panelTabs.setTabs(labels)
          group.panelTabs.setDragPayloads(docked.map(_.surfaceId))
          selectedId.foreach: id =>
            val index = docked.indexWhere(_.surfaceId == id)
            if index >= 0 then group.panelTabs.selectedIndex = index

  /**
   * Rebuild every placed panel's context menu: the plugin's own items first
   * (New File, …), then the window manager's — a "Detach" line that gives the
   * panel a window of its own, and one "Move to …" line per other window.
   * Rebuilt whenever the windows or the panels change, so a panel always
   * offers exactly the windows that are not its current one.
   */
  private[ide] def rebuildMoveMenus(): Unit =
    val wins = windows
    synchronized:
      panelList.toSeq.foreach: panel =>
        panel.content.foreach: content =>
          val here = panel.window
          val others = wins.filter(w => !here.contains(w))
          val hook = panel.contextMenuHook
          val menu = ContextMenu.create()
          hook.foreach(_(menu))
          // The separator keeps the plugin's items apart from the window
          // manager's; Detach is always offered — a panel without other
          // windows to move to can still be given a window of its own.
          if hook.isDefined then menu.addSeparator()
          menu.addItem("Detach").onAction(_ => detachPanel(panel))
          others.foreach: win =>
            val item = menu.addItem(s"Move to ${win.title}")
            item.onAction(_ => movePanel(panel, win))
          content.contextMenu = Some(menu)
    rebuildWindowMenu()

  /** Refresh the Window menu's list of open windows, retaining its actions. */
  private def rebuildWindowMenu(): Unit =
    val (menu, wins, oldItems) = synchronized:
      (windowMenu, windowList.toSeq, windowMenuItems)
    menu.foreach: current =>
      oldItems.foreach(current.removeItem)
      val items = wins.map: win =>
        val item = current.addItem(win.title)
        item.onAction: _ =>
          win.show()
          win.activate()
        item
      synchronized:
        windowMenuItems = items

  // --- output (IdeHost) ------------------------------------------------------------------------------

  private def outputPanel: IdePanel =
    new IdePanel(IdeApp.OutputPanelId, "Output", createOutputContent)

  /**
   * The output panel's content: a read-only text area the reported lines
   * accumulate in. Lines reported before the panel is docked wait in
   * [[outputBuffer]] and are flushed here.
   */
  private def createOutputContent(stack: UiContainer): UiComponent =
    val area = TextArea.create("", stack, IdeWindow.PanelArea)
    area.setEditable(false)
    synchronized:
      outputArea = Some(area)
      if outputBuffer.nonEmpty then
        area.text = outputBuffer.mkString
        outputBuffer.clear()
    area

  override def reportInfo(message: String): Unit = appendOutput(message)

  override def reportError(message: String): Unit =
    appendOutput(s"error: $message")
    reportProblem(IdeProblem("AIDE", message))

  override def problems: Seq[IdeProblem] =
    problemLock.synchronized(problemBuckets.valuesIterator.flatten.toSeq)

  override def reportProblem(problem: IdeProblem): Unit =
    val documentId = problemLock.synchronized:
      reportedProblemId += 1
      s"reported-$reportedProblemId"
    replaceProblems(problem.source, documentId, Seq(problem))

  override def replaceProblems(source: String, documentId: String, values: Seq[IdeProblem]): Unit =
    val snapshotAndListeners = problemLock.synchronized:
      val key = source -> documentId
      if values.isEmpty then problemBuckets.remove(key)
      else problemBuckets.update(key, values.map(_.copy(source = source)))
      (problemBuckets.valuesIterator.flatten.toSeq, problemListeners.values.toSeq)
    snapshotAndListeners._2.foreach(listener => listener(snapshotAndListeners._1))

  override def clearProblems(source: String, documentId: String): Unit =
    replaceProblems(source, documentId, Seq.empty)

  override def onProblemsChanged(listener: Seq[IdeProblem] => Unit): Subscription =
    val (subscription, snapshot) = problemLock.synchronized:
      problemListenerId += 1
      val subscription = Subscription(problemListenerId)
      problemListeners += subscription.handle -> listener
      (subscription, problemBuckets.valuesIterator.flatten.toSeq)
    listener(snapshot)
    subscription

  override def offProblemsChanged(subscription: Subscription): Unit = problemLock.synchronized:
    problemListeners.remove(subscription.handle)

  override def registerProblemHandler(source: String, handler: ProblemHandler): Unit =
    if source == null || source.trim.isEmpty || handler == null then
      reportError("problem handler registration requires a source and handler")
    else synchronized(problemHandlers.update(source, handler))

  override def activateProblem(problem: IdeProblem): Unit =
    val handler = synchronized(problemHandlers.get(problem.source))
    handler match
      case Some(value) => value.onProblemActivated(problem)
      case None => reportInfo(s"no handler is registered for '${problem.source}' problems")

  /**
    * Show the About alert — the application menu's one content item.
    */
  private def showAbout(): Unit =
    val alert = Alert.create(
      "AIDE",
      Seq("OK"),
      "A plugin-based native UI IDE, built on the os-ui macOS native module."
    )
    alert.exec()

  private def appendOutput(message: String): Unit =
    val line = s"$message\n"
    synchronized:
      outputArea match
        case Some(area) => area.text = area.text + line
        case None       => outputBuffer += line

  // --- plugins ------------------------------------------------------------------------------------------

  /**
   * Discover the plugins with `ServiceLoader` (one implementation per plugin
   * module, named by `META-INF/services/osui.ide.IdePlugin`) and load each in
   * classpath order. A plugin that throws — at instantiation or on load — is
   * reported to the output panel and skipped; discovery itself failing is
   * reported too, and the IDE runs without plugins rather than not at all.
   */
  private def loadPlugins(): Unit =
    try
      ServiceLoader.load(classOf[IdePlugin]).iterator().asScala.foreach(loadPlugin)
    catch
      case t if NonFatal(t) =>
        reportError(s"plugin discovery failed: ${describe(t)}")

  private def loadPlugin(plugin: IdePlugin): Unit =
    try
      plugin.onLoad(this)
      synchronized(loadedPlugins += plugin)
      reportInfo(s"loaded plugin '${plugin.name}' (${plugin.id})")
    catch
      case t if NonFatal(t) =>
        reportError(s"plugin '${plugin.id}' failed to load: ${describe(t)}")

  /** The loaded plugins in load order — package-visible so the specs can reach
    * a plugin instance (the host itself never introspects them). */
  private[ide] def plugins: Seq[IdePlugin] = synchronized(loadedPlugins.toSeq)

  /** Unload the plugins in reverse load order; never throws. */
  def shutdown(): Unit =
    val plugins = synchronized:
      val p = loadedPlugins.reverse
      loadedPlugins.clear()
      p
    plugins.foreach: plugin =>
      try plugin.onUnload()
      catch
        case t if NonFatal(t) =>
          reportError(s"plugin '${plugin.id}' failed to unload: ${describe(t)}")
    // The plugins are gone (the settings watch with them), so no further theme
    // work can be submitted; stop the applier thread.
    themeApplier.shutdown()

  private def describe(t: Throwable): String =
    val msg = t.getMessage
    if msg == null || msg.isEmpty then t.getClass.getSimpleName else msg

object IdeApp:
  private[ide] val TabPayloadPrefix = "aide-tab:"
  private[ide] val EditorGroupPayloadPrefix = "aide-editor-group:"

  private[ide] final case class WindowTab(
      path: Option[String],
      text: Option[String],
      dirty: Boolean
  )

  private[ide] sealed trait WorkspaceNode

  private[ide] final case class WorkspaceSplit(
      orientation: SplitOrientation,
      dividerPosition: Int,
      children: Seq[WorkspaceNode]
  ) extends WorkspaceNode

  private[ide] final case class WorkspacePaneLayout(
      panelIds: Seq[String],
      selectedPanel: Int,
      hasPanelGroup: Boolean,
      editor: Option[WorkspaceEditorGroup],
      selectedView: Option[String],
      active: Boolean
  ) extends WorkspaceNode

  private[ide] final case class WorkspaceEditorGroup(
      tabs: Seq[WindowTab],
      selectedTab: Int
  )

  private[ide] final case class WindowLayout(
      bounds: Rectangle,
      dividerPosition: Int,
      panelIds: Seq[String],
      tabs: Seq[WindowTab],
      selectedTab: Int,
      panelsOnly: Boolean,
      workspace: Option[WorkspaceNode] = None,
      closedPanelIds: Seq[String] = Seq.empty
  )

  private[ide] val NewThemeTitle = "New Theme…"
  private[ide] val NewThemeDialogTitle = "New Theme"
  private[ide] val NewThemeNameLabel = "Theme name:"
  private[ide] val NewThemeNamePlaceholder = "Theme name"
  private[ide] val NewThemeCreateTitle = "Create"
  private[ide] val NewThemeCancelTitle = "Cancel"
  private[ide] val CreatedCode = 0
  private[ide] val CancelCode = 1

  /** Boot the host: menus, commands, output panel, then the plugins. */
  def boot(): IdeApp = new IdeApp()

  /** The core's built-in key bindings, by command id. */
  private[ide] val DefaultBindings: Map[String, String] = Map(
    "file.new" -> "cmd+n",
    "window.new" -> "cmd+shift+n",
    "file.open" -> "cmd+o",
    "file.save" -> "cmd+s",
    "file.saveAs" -> "cmd+shift+s",
    "window.close" -> "cmd+w",
    "app.quit" -> "cmd+q",
    "edit.undo" -> "cmd+z",
    "edit.redo" -> "cmd+shift+z",
    "edit.cut" -> "cmd+x",
    "edit.copy" -> "cmd+c",
    "edit.paste" -> "cmd+v",
    "edit.selectAll" -> "cmd+a",
    "editor.complete" -> "ctrl+space"
  )

  /** The output panel's id — the one panel the core always provides. */
  val OutputPanelId = "aide.output"

  /** The built-in Editor view provider id and menu title. */
  private[ide] val EditorViewId = "aide.editor"
  private[ide] val EditorViewTitle = "Editor"
