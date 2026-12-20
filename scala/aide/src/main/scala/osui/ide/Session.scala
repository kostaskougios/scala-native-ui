package osui.ide

import osui.common.Rectangle
import osui.common.SplitOrientation

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Properties
import java.util.LinkedHashMap
import java.util.ArrayList
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml as SnakeYaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.representer.Representer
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
  def windowLayoutFile: Path = settingsDirectory.resolve("window-layout.yaml")
  private def legacyWindowLayoutFile: Path = settingsDirectory.resolve("window-layout.properties")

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
      case Some(layouts) if layouts.nonEmpty =>
        app.restoreWindows(layouts)
        app.restoreClosedPanels(layouts.head.closedPanelIds)
      case _                                 => app.openWindow()

  /** Save the current windows, tabs, panel assignments and dirty buffers. */
  def saveWindowLayout(app: IdeApp): Unit =
    try
      val windows = app.windows.map: win =>
        val b = win.window.bounds
        Map(
          "bounds" -> Map("x" -> b.x, "y" -> b.y, "width" -> b.width, "height" -> b.height),
          "panelsOnly" -> win.isPanelsOnly,
          "workspace" -> writeNode(win.workspaceSnapshot)
        )
      val document = Map(
        "version" -> 1,
        "closedPanels" -> app.panels.filter(_.closed).map(_.id),
        "windows" -> windows
      )
      Files.createDirectories(windowLayoutFile.getParent)
      Files.writeString(windowLayoutFile, yaml.dump(javaValue(document)), StandardCharsets.UTF_8)
    catch
      case t if NonFatal(t) =>
        app.reportError(s"could not save window layout: ${describe(t)}")

  private def writeNode(node: IdeApp.WorkspaceNode): Map[String, Any] = node match
    case split: IdeApp.WorkspaceSplit =>
      Map("type" -> "split", "orientation" -> split.orientation.jniValue,
        "divider" -> split.dividerPosition, "children" -> split.children.map(writeNode))
    case pane: IdeApp.WorkspacePaneLayout =>
      val base = Map[String, Any]("type" -> "pane", "panels" -> pane.panelIds,
        "selectedPanel" -> pane.selectedPanel, "panelGroup" -> pane.hasPanelGroup,
        "active" -> pane.active, "selectedView" -> pane.selectedView.getOrElse(""))
      base ++ pane.editor.map: editor =>
        "editor" -> Map("selectedTab" -> editor.selectedTab, "tabs" -> editor.tabs.map: tab =>
          Map("dirty" -> tab.dirty) ++ tab.path.map("path" -> _) ++ tab.text.map("text" -> _))

  private val yamlLoaderOptions = new LoaderOptions
  private val yamlDumperOptions = new DumperOptions
  private val yaml = new SnakeYaml(new SafeConstructor(yamlLoaderOptions),
    new Representer(yamlDumperOptions), yamlDumperOptions, yamlLoaderOptions)

  private def javaValue(value: Any): AnyRef = value match
    case map: Map[?, ?] =>
      val result = new LinkedHashMap[String, Object]()
      map.foreach((key, child) => result.put(key.toString, javaValue(child)))
      result
    case seq: Seq[?] =>
      val result = new ArrayList[Object]()
      seq.foreach(child => result.add(javaValue(child)))
      result
    case null => null
    case scalar: AnyRef => scalar
    case scalar => scalar.toString

  /** Load the saved workspace, reporting malformed or unreadable state. */
  private[ide] def loadWindowLayout(app: IdeApp): Option[Seq[IdeApp.WindowLayout]] =
    if Files.exists(windowLayoutFile) then
      try Some(readYamlLayout(Files.readString(windowLayoutFile, StandardCharsets.UTF_8)))
      catch
        case t if NonFatal(t) =>
          app.reportError(s"could not restore window layout: ${describe(t)}")
          None
    else loadLegacyWindowLayout(app)

  private def readYamlLayout(text: String): Seq[IdeApp.WindowLayout] =
    val root = asMap(yaml.load[Any](text))
    val closed = asSeq(root.getOrElse("closedPanels", Seq.empty)).map(_.toString)
    asSeq(root("windows")).map: rawWindow =>
      val win = asMap(rawWindow)
      val bounds = asMap(win("bounds"))
      IdeApp.WindowLayout(
        osui.common.Rectangle(int(bounds("x")), int(bounds("y")), int(bounds("width")), int(bounds("height"))),
        0, Seq.empty, Seq.empty, -1, bool(win("panelsOnly")), Some(readNode(win("workspace"))), closed
      )

  private def readNode(raw: Any): IdeApp.WorkspaceNode =
    val node = asMap(raw)
    node("type").toString match
      case "split" =>
        val orientation = osui.common.SplitOrientation.values.find(_.jniValue == int(node("orientation")))
          .getOrElse(throw new IllegalArgumentException("invalid split orientation"))
        IdeApp.WorkspaceSplit(orientation, int(node("divider")), asSeq(node("children")).map(readNode))
      case "pane" =>
        val editor = node.get("editor").map: rawEditor =>
          val e = asMap(rawEditor)
          IdeApp.WorkspaceEditorGroup(asSeq(e("tabs")).map: rawTab =>
            val tab = asMap(rawTab)
            IdeApp.WindowTab(tab.get("path").map(_.toString),
              tab.get("text").map(_.toString), bool(tab("dirty")))
          , int(e("selectedTab")))
        IdeApp.WorkspacePaneLayout(asSeq(node("panels")).map(_.toString), int(node("selectedPanel")),
          bool(node("panelGroup")), editor, Option(node("selectedView").toString).filter(_.nonEmpty), bool(node("active")))
      case other => throw new IllegalArgumentException(s"unknown workspace node type: $other")

  private def asMap(value: Any): Map[String, Any] = value match
    case map: java.util.Map[?, ?] =>
      import scala.jdk.CollectionConverters.*
      map.asScala.iterator.map((k, v) => k.toString -> v).toMap
    case other => throw new IllegalArgumentException(s"expected YAML mapping, got $other")

  private def asSeq(value: Any): Seq[Any] = value match
    case seq: java.util.List[?] =>
      import scala.jdk.CollectionConverters.*
      seq.asScala.toSeq
    case seq: Seq[?] => seq
    case other => throw new IllegalArgumentException(s"expected YAML sequence, got $other")

  private def int(value: Any): Int = value.toString.toInt
  private def bool(value: Any): Boolean = value.toString.toBoolean

  /** Read old flat properties layouts once, then the next save writes YAML. */
  private def loadLegacyWindowLayout(app: IdeApp): Option[Seq[IdeApp.WindowLayout]] =
    if !Files.exists(legacyWindowLayoutFile) then return None
    try
      val properties = new Properties()
      val input = Files.newInputStream(legacyWindowLayoutFile)
      try properties.load(input)
      finally input.close()
      val count = readCount(properties, "window.count")
      val version = properties.getProperty("layout.version", "1").toInt
      val closedPanelCount = properties.getProperty("closed.panel.count", "0").toInt
      require(closedPanelCount >= 0 && closedPanelCount <= 1000,
        s"invalid closed.panel.count: $closedPanelCount")
      val closedPanelIds = (0 until closedPanelCount).map(index =>
        required(properties, s"closed.panel.$index")
      )
      Some((0 until count).map: index =>
        val prefix = s"window.$index."
        val width = requiredInt(properties, prefix + "width")
        val height = requiredInt(properties, prefix + "height")
        require(width > 0 && height > 0, "window bounds must have positive size")
        val workspace = if version >= 2 then Some(readWorkspace(properties, prefix)) else None
        val (divider, panels, tabs, selectedTab) =
          if version >= 2 then (0, Seq.empty[String], Seq.empty[IdeApp.WindowTab], -1)
          else
            val panelCount = readCount(properties, prefix + "panel.count")
            val tabCount = readCount(properties, prefix + "tab.count")
            val panels =
              (0 until panelCount).map(i => required(properties, prefix + s"panel.$i"))
            val tabs =
              (0 until tabCount).map: tabIndex =>
                readTab(properties, prefix + s"tab.$tabIndex.")
            (
              requiredInt(properties, prefix + "divider"),
              panels,
              tabs,
              properties.getProperty(prefix + "tab.selected", "-1").toInt
            )
        IdeApp.WindowLayout(
          Rectangle(
            requiredInt(properties, prefix + "x"),
            requiredInt(properties, prefix + "y"),
            width,
            height
          ),
          divider,
          panels,
          tabs,
          selectedTab,
          properties.getProperty(prefix + "panelsOnly", "false").toBoolean,
          workspace,
          closedPanelIds
        )
      )
    catch
      case t if NonFatal(t) =>
        app.reportError(s"could not restore window layout: ${describe(t)}")
        None

  private def readWorkspace(
      properties: Properties,
      windowPrefix: String
  ): IdeApp.WorkspaceNode =
    val count = readCount(properties, windowPrefix + "node.count")
    require(count > 0, "saved workspace must contain a node")
    val visited = scala.collection.mutable.Set.empty[Int]

    def readNode(id: Int): IdeApp.WorkspaceNode =
      require(id >= 0 && id < count, s"invalid workspace node id: $id")
      require(visited.add(id), s"workspace node $id is referenced more than once")
      val nodePrefix = windowPrefix + s"node.$id."
      required(properties, nodePrefix + "type") match
        case "split" =>
          val orientationValue = requiredInt(properties, nodePrefix + "orientation")
          val orientation = SplitOrientation.values.find(_.jniValue == orientationValue).getOrElse(
            throw new IllegalArgumentException(s"invalid split orientation: $orientationValue")
          )
          val childCount = readCount(properties, nodePrefix + "child.count")
          require(childCount > 0, "a saved split must have at least one child")
          val children =
            (0 until childCount).map: index =>
              readNode(requiredInt(properties, nodePrefix + s"child.$index"))
          IdeApp.WorkspaceSplit(
            orientation,
            requiredInt(properties, nodePrefix + "divider"),
            children
          )
        case "pane" =>
          val panelCount = readCount(properties, nodePrefix + "panel.count")
          val panels =
            (0 until panelCount).map(index =>
              required(properties, nodePrefix + s"panel.$index")
            )
          val editor =
            if properties.getProperty(nodePrefix + "editor.present", "false").toBoolean then
              val tabCount = readCount(properties, nodePrefix + "tab.count")
              val tabs =
                (0 until tabCount).map(index =>
                  readTab(properties, nodePrefix + s"tab.$index.")
                )
              Some(
                IdeApp.WorkspaceEditorGroup(
                  tabs,
                  properties.getProperty(nodePrefix + "tab.selected", "-1").toInt
                )
              )
            else None
          IdeApp.WorkspacePaneLayout(
            panels,
            properties.getProperty(nodePrefix + "panel.selected", "-1").toInt,
            properties.getProperty(nodePrefix + "panel.group", "false").toBoolean,
            editor,
            Option(properties.getProperty(nodePrefix + "view")).filter(_.nonEmpty),
            properties.getProperty(nodePrefix + "active", "false").toBoolean
          )
        case other => throw new IllegalArgumentException(s"invalid workspace node type: $other")

    val root = readNode(requiredInt(properties, windowPrefix + "node.root"))
    require(visited.size == count, "saved workspace contains unreachable nodes")
    root

  private def readTab(properties: Properties, prefix: String): IdeApp.WindowTab =
    IdeApp.WindowTab(
      Option(properties.getProperty(prefix + "path")),
      Option(properties.getProperty(prefix + "text")),
      properties.getProperty(prefix + "dirty", "false").toBoolean
    )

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
