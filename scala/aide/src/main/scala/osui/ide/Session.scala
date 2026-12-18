package osui.ide

import osui.common.Rectangle

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Properties
import scala.util.control.NonFatal

/**
 * The IDE session: the open project and window workspace remembered across
 * runs, and restored at boot.
 *
 * The project is remembered as its path — a single line — in a file under
 * `~/.aide`, the same directory the settings plugin reads (and the same
 * `aide.settings.dir` override the tests use to keep their hands off the real
 * home). Every project change is written; closing the project drops the file;
 * a project that no longer exists is forgotten rather than opened.
 *
 * At boot the IDE opens the remembered project and restores its saved window
 * workspace. A directory passed on the command line wins over the remembered
 * project — an argument that is not a directory is reported and passed over,
 * never fatal. The session is the launcher's: the core host knows nothing of
 * it, so a bare boot (a test, a plugin host) changes nothing on disk unless a
 * session is started against it.
 */
object Session:

  /** The file the open project is remembered in. */
  def file: Path =
    settingsDirectory.resolve("last-project")

  /** The saved layout of IDE windows. */
  def windowLayoutFile: Path = settingsDirectory.resolve("window-layout.properties")

  private def settingsDirectory: Path =
    sys.props
      .get("aide.settings.dir")
      .map(Paths.get(_))
      .getOrElse(Paths.get(sys.props("user.home"), ".aide"))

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
    loadWindowLayout(app) match
      case Some(layouts) if layouts.nonEmpty => app.restoreWindows(layouts)
      case _                                 => app.openWindow()

  /** Save the current windows, tabs, panel assignments and dirty buffers. */
  def saveWindowLayout(app: IdeApp): Unit =
    try
      val properties = new Properties()
      val windows = app.windows
      properties.setProperty("window.count", windows.length.toString)
      windows.zipWithIndex.foreach: (win, windowIndex) =>
        val prefix = s"window.$windowIndex."
        val bounds = win.window.bounds
        properties.setProperty(prefix + "x", bounds.x.toString)
        properties.setProperty(prefix + "y", bounds.y.toString)
        properties.setProperty(prefix + "width", bounds.width.toString)
        properties.setProperty(prefix + "height", bounds.height.toString)
        properties.setProperty(prefix + "divider", win.dividerPosition.toString)
        properties.setProperty(prefix + "panelsOnly", (!win.rightPane.isVisible).toString)
        properties.setProperty(prefix + "panel.count", win.panels.length.toString)
        win.panels.zipWithIndex.foreach: (panel, panelIndex) =>
          properties.setProperty(prefix + s"panel.$panelIndex", panel.id)
        val editors = win.editorTabs.editors
        properties.setProperty(prefix + "tab.count", editors.length.toString)
        properties.setProperty(prefix + "tab.selected", win.editorTabs.strip.selectedIndex.toString)
        editors.zipWithIndex.foreach: (editor, tabIndex) =>
          val tabPrefix = prefix + s"tab.$tabIndex."
          editor.path.foreach(path => properties.setProperty(tabPrefix + "path", path.toString))
          properties.setProperty(tabPrefix + "dirty", editor.isDirty.toString)
          if editor.path.isEmpty || editor.isDirty then
            properties.setProperty(tabPrefix + "text", editor.text)
      Files.createDirectories(windowLayoutFile.getParent)
      val output = Files.newOutputStream(windowLayoutFile)
      try properties.store(output, "AIDE window layout")
      finally output.close()
    catch
      case t if NonFatal(t) =>
        app.reportError(s"could not save window layout: ${describe(t)}")

  /** Load the saved workspace, reporting malformed or unreadable state. */
  private[ide] def loadWindowLayout(app: IdeApp): Option[Seq[IdeApp.WindowLayout]] =
    if !Files.exists(windowLayoutFile) then return None
    try
      val properties = new Properties()
      val input = Files.newInputStream(windowLayoutFile)
      try properties.load(input)
      finally input.close()
      val count = readCount(properties, "window.count")
      Some((0 until count).map: index =>
        val prefix = s"window.$index."
        val width = requiredInt(properties, prefix + "width")
        val height = requiredInt(properties, prefix + "height")
        require(width > 0 && height > 0, "window bounds must have positive size")
        val panelCount = readCount(properties, prefix + "panel.count")
        val tabCount = readCount(properties, prefix + "tab.count")
        val panels =
          (0 until panelCount).map(i => required(properties, prefix + s"panel.$i"))
        val tabs =
          (0 until tabCount).map: tabIndex =>
            val tabPrefix = prefix + s"tab.$tabIndex."
            val path = Option(properties.getProperty(tabPrefix + "path"))
            val text = Option(properties.getProperty(tabPrefix + "text"))
            val dirty = properties.getProperty(tabPrefix + "dirty", "false").toBoolean
            IdeApp.WindowTab(path, text, dirty)
        IdeApp.WindowLayout(
          Rectangle(
            requiredInt(properties, prefix + "x"),
            requiredInt(properties, prefix + "y"),
            width,
            height
          ),
          requiredInt(properties, prefix + "divider"),
          panels,
          tabs,
          properties.getProperty(prefix + "tab.selected", "-1").toInt,
          properties.getProperty(prefix + "panelsOnly", "false").toBoolean
        )
      )
    catch
      case t if NonFatal(t) =>
        app.reportError(s"could not restore window layout: ${describe(t)}")
        None

  private def required(properties: Properties, key: String): String =
    Option(properties.getProperty(key)).getOrElse(throw new IllegalArgumentException(s"missing $key"))

  private def requiredInt(properties: Properties, key: String): Int =
    required(properties, key).toInt

  private def readCount(properties: Properties, key: String): Int =
    val count = requiredInt(properties, key)
    require(count >= 0 && count <= 1000, s"invalid $key: $count")
    count

  private def describe(t: Throwable): String =
    Option(t.getMessage).filter(_.nonEmpty).getOrElse(t.getClass.getSimpleName)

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