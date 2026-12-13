package osui.ide.files

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.TreeNode

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import scala.jdk.CollectionConverters.*

/**
 * The project walk without the widget: the flat node list and parallel paths,
 * the dirs-first ordering, and the robustness paths — a missing directory, a
 * symlink cycle, an unreadable directory.
 */
class ProjectTreeSpec extends AnyFlatSpec with Matchers:

  private def labels(nodes: Seq[TreeNode]): Seq[String] = nodes.map(_.label)
  private def parents(nodes: Seq[TreeNode]): Seq[Int] = nodes.map(_.parent)

  "ProjectTree.build" should "list the root and its children, directories first" in:
    val root = Files.createTempDirectory("aide-pt")
    Files.createDirectories(root.resolve("notes"))
    Files.writeString(root.resolve("alpha.txt"), "")
    Files.writeString(root.resolve("zebra.md"), "")
    Files.writeString(root.resolve("notes").resolve("inner.txt"), "")

    val (nodes, paths) = ProjectTree.build(root)

    labels(nodes) shouldBe Seq(
      root.getFileName.toString, "notes", "alpha.txt", "zebra.md", "inner.txt"
    )
    parents(nodes) shouldBe Seq(-1, 0, 0, 0, 1)
    paths shouldBe Vector(
      root,
      root.resolve("notes"),
      root.resolve("alpha.txt"),
      root.resolve("zebra.md"),
      root.resolve("notes").resolve("inner.txt")
    )

  it should "sort entries case-insensitively within each kind" in:
    val root = Files.createTempDirectory("aide-pt-sort")
    Files.createDirectories(root.resolve("Zeta"))
    Files.createFile(root.resolve("beta.txt"))
    Files.createFile(root.resolve("Alpha.txt"))

    val (nodes, _) = ProjectTree.build(root)
    labels(nodes) shouldBe Seq(root.getFileName.toString, "Zeta", "Alpha.txt", "beta.txt")

  it should "read a missing directory as just its root node" in:
    val absent = Files.createTempDirectory("aide-pt-gone").resolve("nope")
    val (nodes, paths) = ProjectTree.build(absent)
    labels(nodes) should have length 1
    paths should have length 1

  it should "cut a symlink cycle" in:
    val root = Files.createTempDirectory("aide-pt-cycle")
    Files.createFile(root.resolve("child.txt"))
    // "loop" points back at the project root: descending into it would never
    // end, so the walk enters each real directory at most once.
    Files.createSymbolicLink(root.resolve("loop"), root)

    val (nodes, _) = ProjectTree.build(root)
    // "loop" is a directory (it follows the link) but stays a leaf; it still
    // sorts with the directories, ahead of the file.
    labels(nodes) shouldBe Seq(root.getFileName.toString, "loop", "child.txt")

  it should "keep an unreadable directory a leaf" in:
    val locked = Files.createTempDirectory("aide-pt-locked")
    Files.createFile(locked.resolve("hidden.txt"))
    val perms = Files.getPosixFilePermissions(locked)
    try
      Files.setPosixFilePermissions(locked, Set.empty[PosixFilePermission].asJava)
      // The mode bits do not apply to a privileged run; the walk then lists
      // anyway, and there is nothing to assert beyond not crashing.
      if Files.isReadable(locked) then
        ProjectTree.build(locked)
        succeed
      else
        val (nodes, _) = ProjectTree.build(locked)
        labels(nodes) should have length 1
    finally Files.setPosixFilePermissions(locked, perms)