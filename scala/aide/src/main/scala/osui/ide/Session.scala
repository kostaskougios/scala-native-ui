package osui.ide

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import scala.util.control.NonFatal

/**
 * The IDE session: the open project remembered across runs, and the project
 * opened at boot.
 *
 * The project is remembered as its path — a single line — in a file under
 * `~/.aide`, the same directory the settings plugin reads (and the same
 * `aide.settings.dir` override the tests use to keep their hands off the real
 * home). Every project change is written; closing the project drops the file;
 * a project that no longer exists is forgotten rather than opened.
 *
 * At boot the IDE opens the remembered project. A directory passed on the
 * command line wins over it — an argument that is not a directory is reported
 * and passed over, never fatal. The session is the launcher's: the core host
 * knows nothing of it, so a bare boot (a test, a plugin host) changes nothing
 * on disk unless a session is started against it.
 */
object Session:

  /** The file the open project is remembered in. */
  def file: Path =
    val dir = sys.props
      .get("aide.settings.dir")
      .map(Paths.get(_))
      .getOrElse(Paths.get(sys.props("user.home"), ".aide"))
    dir.resolve("last-project")

  /**
   * The project to open at boot: the first command-line argument when it names
   * a directory, else the remembered one. An argument that is not a directory
   * is reported and passed over.
   */
  private[ide] def initialProject(app: IdeApp, args: Seq[String]): Option[Path] =
    val fromCommandLine = args.headOption.flatMap: arg =>
      val path = Paths.get(arg)
      if Files.isDirectory(path) then Some(path.toAbsolutePath)
      else
        app.reportError(s"not a directory: $arg")
        None
    fromCommandLine.orElse(load())

  /**
   * Start the session against `app`: every project change is remembered (a
   * close forgets), and the initial project — a command-line directory, else
   * the remembered one — opens.
   */
  def start(app: IdeApp, args: Seq[String]): Unit =
    app.onProjectChanged: dir =>
      dir match
        case Some(d) => save(d)
        case None => clear()
    initialProject(app, args).foreach(app.setProject)

  /** Remember `dir` as the open project. Never fatal. */
  def save(dir: Path): Unit =
    try
      Files.createDirectories(file.getParent)
      Files.writeString(file, dir.toAbsolutePath.toString, StandardCharsets.UTF_8)
    catch case t if NonFatal(t) => ()

  /** Drop the remembered project. Never fatal. */
  def clear(): Unit =
    try Files.deleteIfExists(file)
    catch case t if NonFatal(t) => ()

  /**
   * The remembered project, if the file holds one that still exists as a
   * directory; a missing, empty, stale or unreadable file remembers nothing.
   */
  def load(): Option[Path] =
    try
      val text = Files.readString(file, StandardCharsets.UTF_8).trim
      if text.isEmpty then None
      else
        val path = Paths.get(text)
        if Files.isDirectory(path) then Some(path) else None
    catch case t if NonFatal(t) => None