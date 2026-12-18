package osui.ide.files

import osui.common.TreeNode
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiTimer
import osui.common.VerticalAlignment
import osui.ide.IdeHost
import osui.ide.IdePanel
import osui.ide.IdePlugin
import osui.ide.IdeWindow
import osui.ui.Timer
import osui.ui.Tree

import java.nio.file.Files
import java.nio.file.Path
import scala.collection.mutable
import scala.util.control.NonFatal

/**
 * The file tree plugin: the open project's directory hierarchy in a dockable
 * panel — a [[osui.common.UiTree]] of the project root, refreshed whenever the
 * project changes.
 *
 * Activating a node is the open gesture: a file opens in the active window's
 * editor ([[IdeHost.openFile]]), a directory toggles its expansion.
 * The View menu opens another project tree in the active window. Its labeled
 * panel tab can be dragged to another window or outside a window to detach it.
 * Right-clicking the panel still offers New File and New Directory, created in
 * the selected node's directory (or the project root when nothing is selected),
 * followed by the window manager's move actions.
 *
 * Each View-menu action creates an independent panel and tree, so the project
 * can be browsed in several windows at once. A tree follows its panel between
 * windows, retaining its own selection and expansion state.
 *
 * The plugin polls a recursive project-tree snapshot, so changes in nested
 * directories refresh every open tree, not only changes to the root folder.
 */
final class FileTreePlugin extends IdePlugin:

  override def id: String = FileTreePlugin.PluginId
  override def name: String = FileTreePlugin.PluginName

  private var host: Option[IdeHost] = None

  private final class TreeInstance(val id: String):
    var tree: Option[Tree] = None
    var paths: Vector[Path] = Vector.empty
    lazy val panel: IdePanel =
      new IdePanel(id, FileTreePlugin.PanelTitle, stack => createContent(this, stack))

  private val instances = mutable.ArrayBuffer.empty[TreeInstance]
  private var instanceCounter = 0L

  // --- the project-tree watch ---------------------------------------------------

  /** The poll timer, once the watch has been started. */
  private var watch: Option[UiTimer] = None

  /** The root folder and recursive tree snapshot last observed by the poll. */
  private var watchedRoot: Option[Path] = None
  private var lastSnapshot: Option[(Seq[TreeNode], Vector[Path], Vector[Boolean])] = None

  override def onLoad(host: IdeHost): Unit =
    this.host = Some(host)
    val initial = createInstance(FileTreePlugin.PanelId)
    host.registerPanel(initial.panel)
    host.registerView(new osui.ide.IdeViewProvider:
      override def id: String = FileTreePlugin.ViewId
      override def title: String = FileTreePlugin.ViewTitle
      override def open(host: IdeHost, window: IdeWindow): Unit =
        val instance = createInstance(nextInstanceId())
        host.registerPanel(instance.panel)
        host.showPanel(instance.panel, window)
      override def restorePanel(host: IdeHost, panelId: String): Option[IdePanel] =
        restoreInstance(panelId)
    )
    host.onProjectChanged: root =>
      refresh()
      repointWatch(root)
    // A project already open when the plugin loads is watched too.
    repointWatch(host.project)

  override def onUnload(): Unit =
    stopWatch()
    host = None
    instances.foreach: instance =>
      instance.tree = None
      instance.paths = Vector.empty
    instances.clear()

  private def createInstance(id: String): TreeInstance =
    val instance = new TreeInstance(id)
    instance.panel.onClose = Some(() =>
      instance.tree = None
      instance.paths = Vector.empty
    )
    instance.panel.setContextMenuHook: menu =>
      val newFileItem = menu.addItem("New File")
      newFileItem.onAction(_ => createFile(instance))
      val newDirItem = menu.addItem("New Directory")
      newDirItem.onAction(_ => createDirectory(instance))
    instances += instance
    instance

  private def nextInstanceId(): String =
    instanceCounter += 1
    s"${FileTreePlugin.PanelId}-$instanceCounter"

  private def restoreInstance(id: String): Option[IdePanel] =
    val prefix = s"${FileTreePlugin.PanelId}-"
    if id.startsWith(prefix) then
      id.stripPrefix(prefix).toLongOption.filter(_ > 0).map: number =>
        instanceCounter = math.max(instanceCounter, number)
        createInstance(id).panel
    else None

  // --- the panel content -------------------------------------------------------

  /** Build the content: the tree, wired to open what it activates. */
  private def createContent(instance: TreeInstance, stack: UiContainer): UiComponent =
    val created = Tree.create(Nil, stack, IdeWindow.PanelArea)
    created.verticalAlignment = VerticalAlignment.Center
    created.onItemActivated(e => activate(instance, e.index))
    instance.tree = Some(created)
    fill(instance, created)
    created

  /**
   * Re-read the project into the tree. The content dies with the last window
   * (the panel stays undocked until the next one opens), so with no window
   * open there is nothing to fill — the factory does it when a window comes
   * back.
   */
  private def refresh(): Unit =
    if host.exists(_.windows.nonEmpty) then
      instances.foreach(instance => instance.tree.foreach(widget => fill(instance, widget)))

  /** One activation: a file opens in the editor, a directory toggles. */
  private def activate(instance: TreeInstance, index: Int): Unit =
    if index >= 0 && index < instance.paths.length then
      val path = instance.paths(index)
      if isDirectory(path) then
        instance.tree.foreach(t => t.setExpanded(index, !t.isExpanded(index)))
      else
        host.foreach(_.openFile(path, instance.panel))

  /**
   * Fill `widget` with the open project's hierarchy — nothing when no project
   * is open — with the root expanded so its top level shows at once.
   */
  private def fill(instance: TreeInstance, widget: Tree): Unit =
    val oldPaths = instance.paths
    val oldSelection = oldPaths.lift(widget.selectedIndex)
    val expanded = oldPaths.indices.collect:
      case index if widget.isExpanded(index) => oldPaths(index)
    val (nodes, next) = host.flatMap(_.project) match
      case Some(dir) => ProjectTree.build(dir)
      case None => (Nil, Vector.empty)
    widget.setNodes(withIcons(nodes, next))
    instance.paths = next
    if oldPaths.isEmpty then
      if nodes.nonEmpty then widget.setExpanded(0, true)
    else
      next.indices.foreach: index =>
        if expanded.contains(next(index)) then widget.setExpanded(index, true)
      val selectedIndex = oldSelection.map(next.indexOf).getOrElse(-1)
      if selectedIndex >= 0 then widget.selectedIndex = selectedIndex

  /**
   * Give each node its icon: a folder for a directory, and for a file the icon
   * the editor config registered for its type — a generic document when the
   * type has none. The tree walk is host-free, so this — where the host and
   * with it the registered configs live — is what supplies the icons.
   */
  private def withIcons(nodes: Seq[TreeNode], paths: Vector[Path]): Seq[TreeNode] =
    nodes.zip(paths).map: (node, path) =>
      node.copy(icon =
        if isDirectory(path) then FileTreePlugin.DirectoryIcon
        else
          host
            .flatMap(_.editorConfig(path))
            .map(_.icon)
            .filter(_.nonEmpty)
            .getOrElse(FileTreePlugin.FileIcon)
      )

  private def isDirectory(path: Path): Boolean =
    try Files.isDirectory(path)
    catch case t if NonFatal(t) => false

  // --- project-tree watch -------------------------------------------------------

  /**
   * Re-point the watch at `root`: the running timer stops, and a fresh poll
   * timer starts when a root is given. The watch follows the project — when
   * the project changes the root moves with it, and when the project closes
   * (`None`) the watch stops.
   */
  private def repointWatch(root: Option[Path]): Unit =
    stopWatch()
    root.foreach(startWatch)

  private def startWatch(dir: Path): Unit =
    watchedRoot = Some(dir)
    lastSnapshot = Some(snapshot(dir))
    val created = Timer.create(FileTreePlugin.pollMs)
    created.onTick(_ => check())
    created.start()
    watch = Some(created)

  /** Stop the watch; a no-op when it is not running. */
  private def stopWatch(): Unit =
    watch.foreach(_.stop())
    watch = None
    watchedRoot = None
    lastSnapshot = None

  /**
   * The poll itself compares the recursive tree, so nested directory changes
   * are noticed as well as root-level changes. Public so tests can drive one
   * check deterministically instead of waiting for a real tick.
   */
  def check(): Unit =
    for
      dir <- watchedRoot
      current = snapshot(dir)
      if !lastSnapshot.contains(current)
    do
      lastSnapshot = Some(current)
      refresh()

  private def snapshot(dir: Path): (Seq[TreeNode], Vector[Path], Vector[Boolean]) =
    val (nodes, paths) = ProjectTree.build(dir)
    (nodes, paths, paths.map(isDirectory))

  // --- create actions ----------------------------------------------------------

  /**
    * The directory a new file or directory lands in: the selected node's
    * directory (the file's parent when a file is selected, the directory
    * itself when a directory is), else the project root.
    */
  private def targetDirectory(instance: TreeInstance): Option[Path] =
    instance.tree
      .flatMap(widget => selectedDirectory(instance, widget))
      .orElse(host.flatMap(_.project))

  private def selectedDirectory(instance: TreeInstance, widget: Tree): Option[Path] =
    val index = widget.selectedIndex
    if index < 0 || index >= instance.paths.length then None
    else
      val path = instance.paths(index)
      if isDirectory(path) then Some(path)
      else Option(path.getParent)

  /** Create `base` in `dir` with a numeric suffix when it is taken. */
  private def uniquePath(dir: Path, base: String): Path =
    var candidate = dir.resolve(base)
    var n = 2
    while Files.exists(candidate) do
      val dot = base.lastIndexOf('.')
      val name = if dot > 0 && dot < base.length - 1 then
        base.substring(0, dot) + "-" + n + base.substring(dot)
      else base + "-" + n
      candidate = dir.resolve(name)
      n += 1
    candidate

  private def createFile(instance: TreeInstance): Unit =
    targetDirectory(instance).foreach: dir =>
      try
        val file = uniquePath(dir, "untitled.txt")
        Files.createFile(file)
        refresh()
      catch case t if NonFatal(t) => host.foreach(_.reportError(s"could not create a file: ${t.getMessage}"))

  private def createDirectory(instance: TreeInstance): Unit =
    targetDirectory(instance).foreach: dir =>
      try
        val target = uniquePath(dir, "new-folder")
        Files.createDirectory(target)
        refresh()
      catch case t if NonFatal(t) => host.foreach(_.reportError(s"could not create a directory: ${t.getMessage}"))

object FileTreePlugin:
  /** The plugin's id, as the service file names it. */
  val PluginId: String = "aide.files"

  /** The plugin's display name. */
  val PluginName: String = "Files"

  /** The dockable panel's id. */
  val PanelId: String = "aide.files"

  /** The dockable panel's title. */
  val PanelTitle: String = "Project"

  /** The View-menu provider's id and label. */
  val ViewId: String = "aide.files.view"
  val ViewTitle: String = "File Tree"

  /** The icon a directory node renders: the system folder symbol. */
  val DirectoryIcon: String = "folder"

  /** The icon a file node renders when its type registers none: the system
    * generic-document symbol. */
  val FileIcon: String = "doc"

  /** How often the project-tree watch polls its recursive snapshot, in
    * milliseconds — a second by default, shortened by `aide.files.poll` (what
    * the tests use to drive the watch without waiting on the real interval). */
  def pollMs: Int =
    sys.props
      .get("aide.files.poll")
      .flatMap(_.toIntOption)
      .filter(_ >= 50)
      .getOrElse(1000)