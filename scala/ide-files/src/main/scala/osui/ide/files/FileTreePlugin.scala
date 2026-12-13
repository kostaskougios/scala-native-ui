package osui.ide.files

import osui.common.UiComponent
import osui.common.UiContainer
import osui.ide.IdeHost
import osui.ide.IdePanel
import osui.ide.IdePlugin
import osui.ide.IdeWindow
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
 * editor ([[IdeHost.openFile]]), a directory toggles its expansion. Right-clicking
 * the panel pops a context menu whose first lines are the create actions — New
 * File and New Directory, created in the selected node's directory (or the
 * project root when nothing is selected) — followed by the window manager's
 * "Move to …" lines. The window manager owns the menu; the plugin contributes
 * its items through a hook on the panel.
 *
 * The content follows the panel between windows: the factory builds it when
 * the panel is placed (filled from the project already open, if any), it
 * survives a move, and it is dropped when the last window closes — the factory
 * builds a fresh one, filled from the project again, when a window opens.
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

  override def onLoad(host: IdeHost): Unit =
    this.host = Some(host)
    panel.setContextMenuHook: menu =>
      val newFileItem = menu.addItem("New File")
      newFileItem.onAction(_ => createFile())
      val newDirItem = menu.addItem("New Directory")
      newDirItem.onAction(_ => createDirectory())
    host.registerPanel(panel)
    host.onProjectChanged(_ => refresh())

  override def onUnload(): Unit =
    host = None
    tree = None
    paths = Vector.empty

  // --- the panel content -------------------------------------------------------

  /** Build the content: the tree, wired to open what it activates. */
  private def createContent(stack: UiContainer): UiComponent =
    val created = Tree.create(Nil, stack, IdeWindow.PanelArea)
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
        host.foreach(_.openFile(path))

  /**
   * Fill `widget` with the open project's hierarchy — nothing when no project
   * is open — with the root expanded so its top level shows at once.
   */
  private def fill(widget: Tree): Unit =
    val (nodes, next) = host.flatMap(_.project) match
      case Some(dir) => ProjectTree.build(dir)
      case None => (Nil, Vector.empty)
    widget.setNodes(nodes)
    paths = next
    if nodes.nonEmpty then widget.setExpanded(0, true)

  private def isDirectory(path: Path): Boolean =
    try Files.isDirectory(path)
    catch case t if NonFatal(t) => false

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