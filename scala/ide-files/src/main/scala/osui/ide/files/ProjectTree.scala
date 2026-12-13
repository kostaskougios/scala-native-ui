package osui.ide.files

import osui.common.TreeNode

import java.nio.file.Files
import java.nio.file.Path
import scala.collection.mutable
import scala.util.control.NonFatal

/**
 * The open project as a flat node list — what the file tree renders.
 *
 * [[build]] walks the project root breadth-first and answers the tree's flat
 * nodes (each carrying its parent's flat index, `-1` for a root) alongside
 * the parallel paths the widget's flat indices map onto: node `i` is
 * `paths(i)`. Within every level directories come first, and both kinds are
 * sorted case-insensitively by name — the browse order a file manager shows.
 *
 * Robustness: a directory the walk cannot read (permissions, a vanished
 * entry) stays a leaf rather than failing the browse, and a cycle — a symlink
 * pointing back up the tree — is cut: a directory is entered at most once per
 * walk, keyed by its real path.
 */
object ProjectTree:

  /** Build the flat nodes and parallel paths for the project rooted at `root`. */
  def build(root: Path): (Seq[TreeNode], Vector[Path]) =
    val nodes = mutable.ArrayBuffer.empty[TreeNode]
    val paths = mutable.ArrayBuffer.empty[Path]
    // The real paths already entered — a revisit is a symlink cycle.
    val entered = mutable.Set.empty[Path]

    nodes += TreeNode(label(root), -1)
    paths += root
    entered += realPath(root)

    // Breadth-first worklist: (the node index of the directory, the directory).
    val queue = mutable.Queue.empty[(Int, Path)]
    queue.enqueue((0, root))
    while queue.nonEmpty do
      val (parent, dir) = queue.dequeue()
      childrenOf(dir).foreach: child =>
        nodes += TreeNode(label(child), parent)
        val index = nodes.length - 1
        paths += child
        if isDirectory(child) then
          val real = realPath(child)
          if !entered.contains(real) then
            entered += real
            queue.enqueue((index, child))

    (nodes.toSeq, paths.toVector)

  /**
   * The directory's entries: directories first, then the rest, each sorted
   * case-insensitively by name. A directory that cannot be listed answers
   * with none — the node it hangs off stays a leaf.
   */
  private def childrenOf(dir: Path): Seq[Path] =
    try
      val entries = mutable.ArrayBuffer.empty[Path]
      val stream = Files.newDirectoryStream(dir)
      try stream.forEach(p => entries += p)
      finally stream.close()
      entries.toSeq.sortBy(child =>
        (if isDirectory(child) then 0 else 1, label(child).toLowerCase)
      )
    catch
      case t if NonFatal(t) => Nil

  /** Whether `path` is a directory (a symlink counts as what it points at). */
  private def isDirectory(path: Path): Boolean =
    try Files.isDirectory(path)
    catch case t if NonFatal(t) => false

  /** The entry's name — the full path for a filesystem root, which has none. */
  private def label(path: Path): String =
    Option(path.getFileName).map(_.toString).getOrElse(path.toString)

  /**
   * The path's real form, for cycle detection; the path itself when it cannot
   * be resolved (a broken symlink).
   */
  private def realPath(path: Path): Path =
    try path.toRealPath()
    catch case t if NonFatal(t) => path