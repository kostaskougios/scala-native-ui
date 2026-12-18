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
import scala.util.control.NonFatal

/**
 * The file tree plugin: the open project's directory hierarchy in a dockable
 * panel — a [[osui.common.UiTree]] of the project root, refreshed whenever the
 * project changes.
 *
 * Activating a node is the open gesture: a file opens in the active window's
 * editor ([[IdeHost.openFile]]), a directory toggles its expansion.
 * The View menu reveals the project tree in the active window. Its labeled
 * panel tab can be dragged to another window or outside a window to detach it.
 * Right-clicking the panel still offers New File and New Directory, created in
 * the selected node's directory (or the project root when nothing is selected),
 * followed by the window manager's move actions.
 *
 * The content follows the panel between windows: the factory builds it when
 * the panel is placed (filled from the project already open, if any), it
 * survives a move, and it is dropped when the last window closes — the factory
 * builds a fresh one, filled from the project again, when a window opens.
 *
 * The plugin also watches the project root folder: a [[UiTimer]] polls its
 * modification time and the tree refreshes when the folder changes under the
 * IDE (a file added or removed elsewhere), so the panel stays in step without a
 * restart. The watch follows the project — it is re-pointed when the project
 * changes and stopped when the project closes or the plugin unloads.
 */
final class FileTreePlugin extends IdePlugin:

  override def id: String = FileTreePlugin.PluginId
  override def name: String = FileTreePlugin.PluginName

  private val panel =
    new IdePanel(FileTreePlugin.PanelId, FileTreePlugin.PanelTitle, createContent)

  private var host: Option[IdeHost] = None

  /** The tree widget, once the panel's content has been built. */
  private var tree: Option[Tree] = None

  /** The paths parallel to the tree's nodes: node `i` is `paths(i)`. */
  private var paths: Vector[Path] = Vector.empty

  // --- the root-folder watch ---------------------------------------------------

  /** The poll timer, once the watch has been started. */
  private var watch: Option[UiTimer] = None

  /** The root folder the watch polls, and the modification time it last saw. */
  private var watchedRoot: Option[Path] = None
  private var lastMtime: Option[Long] = None

  override def onLoad(host: IdeHost): Unit =
    this.host = Some(host)
    panel.setContextMenuHook: menu =>
      val newFileItem = menu.addItem("New File")
      newFileItem.onAction(_ => createFile())
      val newDirItem = menu.addItem("New Directory")
      newDirItem.onAction(_ => createDirectory())
    host.registerPanel(panel)
    host.registerView(new osui.ide.IdeViewProvider:
      override def id: String = FileTreePlugin.ViewId
      override def title: String = FileTreePlugin.ViewTitle
      override def open(host: IdeHost, window: IdeWindow): Unit =
        host.showPanel(panel, window)
    )
    host.onProjectChanged: root =>
      refresh()
      repointWatch(root)
    // A project already open when the plugin loads is watched too.
    repointWatch(host.project)

  override def onUnload(): Unit =
    stopWatch()
    host = None
    tree = None
    paths = Vector.empty

  // --- the panel content -------------------------------------------------------

  /** Build the content: the tree, wired to open what it activates. */
  private def createContent(stack: UiContainer): UiComponent =
    val created = Tree.create(Nil, stack, IdeWindow.PanelArea)
    created.verticalAlignment = VerticalAlignment.Center
    created.onItemActivated(e => activate(e.index))
    tree = Some(created)
    fill(created)
    created

  /**
   * Re-read the project into the tree. The content dies with the last window
   * (the panel stays undocked until the next one opens), so with no window
   * open there is nothing to fill — the factory does it when a window comes
   * back.
   */
  private def refresh(): Unit =
    if host.exists(_.windows.nonEmpty) then tree.foreach(fill)

  /** One activation: a file opens in the editor, a directory toggles. */
  private def activate(index: Int): Unit =
    if index >= 0 && index < paths.length then
      val path = paths(index)
      if isDirectory(path) then
        tree.foreach(t => t.setExpanded(index, !t.isExpanded(index)))
      else
        host.foreach(_.openFile(path, panel))

  /**
   * Fill `widget` with the open project's hierarchy — nothing when no project
   * is open — with the root expanded so its top level shows at once.
   */
  private def fill(widget: Tree): Unit =
    val (nodes, next) = host.flatMap(_.project) match
      case Some(dir) => ProjectTree.build(dir)
      case None => (Nil, Vector.empty)
    widget.setNodes(withIcons(nodes, next))
    paths = next
    if nodes.nonEmpty then widget.setExpanded(0, true)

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

  // --- root-folder watch ---------------------------------------------------------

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
    lastMtime = Some(mtime(dir))
    val created = Timer.create(FileTreePlugin.pollMs)
    created.onTick(_ => check())
    created.start()
    watch = Some(created)

  /** Stop the watch; a no-op when it is not running. */
  private def stopWatch(): Unit =
    watch.foreach(_.stop())
    watch = None
    watchedRoot = None
    lastMtime = None

  /**
   * The poll itself: when the root folder's modification time has moved since
   * the last check, refresh the tree. Public so a test can drive one check
   * deterministically instead of waiting for a real tick.
   */
  def check(): Unit =
    for
      dir <- watchedRoot
      now = mtime(dir)
      if lastMtime.contains(now) == false
    do
      lastMtime = Some(now)
      refresh()

  /** The root folder's modification time, or `Long.MinValue` when unreadable. */
  private def mtime(dir: Path): Long =
    try Files.getLastModifiedTime(dir).toMillis
    catch case t if NonFatal(t) => Long.MinValue

  // --- create actions ----------------------------------------------------------

  /**
    * The directory a new file or directory lands in: the selected node's
    * directory (the file's parent when a file is selected, the directory
    * itself when a directory is), else the project root.
    */
  private def targetDirectory(): Option[Path] =
    tree.flatMap(t => selectedDirectory(t)).orElse(host.flatMap(_.project))

  private def selectedDirectory(widget: Tree): Option[Path] =
    val index = widget.selectedIndex
    if index < 0 || index >= paths.length then None
    else
      val path = paths(index)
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

  private def createFile(): Unit =
    targetDirectory().foreach: dir =>
      try
        val file = uniquePath(dir, "untitled.txt")
        Files.createFile(file)
        refresh()
      catch case t if NonFatal(t) => host.foreach(_.reportError(s"could not create a file: ${t.getMessage}"))

  private def createDirectory(): Unit =
    targetDirectory().foreach: dir =>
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

  /** How often the root-folder watch polls the modification time, in
    * milliseconds — a second by default, shortened by `aide.files.poll` (what
    * the tests use to drive the watch without waiting on the real interval). */
  def pollMs: Int =
    sys.props
      .get("aide.files.poll")
      .flatMap(_.toIntOption)
      .filter(_ >= 50)
      .getOrElse(1000)