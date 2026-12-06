package osui.macos

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Locates and loads the macOS native library (`osui_jni`).
 *
 * Resolution order:
 *   1. `-Dosui.native.library`   — an absolute path to the dylib
 *   2. `-Dosui.native.library.path` — a directory containing `libosui_jni.dylib`
 *   3. `resource.directory`      — set by sbt; the sub-project base directory
 *   4. `MACOS_NATIVE_PATH` env var
 *   5. walk up from the current working directory looking for `macos/target`
 *   6. standard `java.library.path` search via `System.loadLibrary`
 */
object NativeLoader:
  private val LibraryName = "osui_jni"
  private val DylibName = s"lib$LibraryName.dylib"
  @volatile private var loaded = false

  /** Search a directory for the dylib; returns it if present. */
  private def dylibIn(dir: Path): Option[Path] =
    val direct = dir.resolve(DylibName)
    if Files.isRegularFile(direct) then Some(direct) else None

  /**
   * Walk upwards from a starting directory (inclusive) looking for
   * `<any>/macos/target/libosui_jni.dylib`. Handles sbt's per-project working
   * directories such as `scala/macos`.
   */
  private def walkUpForTarget(start: Path): Option[Path] =
    var cur: Option[Path] = Some(start)
    while cur.isDefined do
      val d = cur.get
      val inTarget = dylibIn(d)
      if inTarget.isDefined then return inTarget
      val inMacosTarget = dylibIn(d.resolve("macos").resolve("target"))
      if inMacosTarget.isDefined then return inMacosTarget
      val parent = Option(d.getParent)
      // Stop at the filesystem root.
      cur = parent
    None

  def ensureLoaded(): Unit = synchronized:
    if loaded then return

    val cwd = Paths.get(".").toAbsolutePath.normalize()

    val explicitLib = Option(System.getProperty("osui.native.library"))
      .filter(_.nonEmpty).map(Paths.get(_))

    val explicitDir = Option(System.getProperty("osui.native.library.path"))
      .filter(_.nonEmpty).map(p => dylibIn(Paths.get(p)))

    // sbt sets this to the sub-project base directory (e.g. scala/macos).
    val resourceDir = Option(System.getProperty("resource.directory"))
      .filter(_.nonEmpty).map(p => walkUpForTarget(Paths.get(p).toAbsolutePath))

    val fromEnv = Option(System.getenv("MACOS_NATIVE_PATH"))
      .filter(_.nonEmpty).map: p =>
        val path = Paths.get(p)
        if Files.isRegularFile(path) then Some(path) else dylibIn(path)

    val chosen = explicitLib
      .orElse(explicitDir.flatten)
      .orElse(resourceDir.flatten)
      .orElse(fromEnv.flatten)
      .orElse(walkUpForTarget(cwd))

    chosen match
      case Some(p) if Files.isRegularFile(p) =>
        System.load(p.toAbsolutePath.toString)
      case _ =>
        // Last resort: the JVM's own search path.
        System.loadLibrary(LibraryName)
    loaded = true

  def isLoaded: Boolean = loaded