package osui.ide.xml

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.ActionEvent
import osui.common.Subscription
import osui.common.UiCheckMenuItem
import osui.common.UiMenu
import osui.common.UiMenuBar
import osui.common.UiMenuItem
import osui.common.UiMenuRadioGroup
import osui.common.UiRadioMenuItem
import osui.ide.CommandRegistry
import osui.ide.EditorConfig
import osui.ide.FileEditor
import osui.ide.IdeHost
import osui.ide.IdeProblem
import osui.ide.IdePanel
import osui.ide.IdeViewProvider
import osui.ide.IdeWindow
import osui.ide.Settings
import osui.ide.Theme
import osui.ide.ThemeStore

import java.nio.file.Path
import scala.collection.mutable

/**
 * The XML plugin's menu and command wiring against a recording stand-in for
 * the host: the `.xml` configuration registered, the "Format" submenu hung off
 * Edit, its lines running the format commands — and nothing else touched, a
 * call to any other host facet being a wiring bug that fails the test.
 *
 * The boot spec covers what the real host does with the wiring (the commands
 * reformatting the editor); this spec covers the shape of the wiring itself.
 */
class XmlMenuWiringSpec extends AnyFlatSpec with Matchers:

  "XmlPlugin" should "register the .xml editor configuration" in:
    val host = RecordingHost()
    new XmlPlugin().onLoad(host)

    host.fileEditors should have length 1
    val (extension, config) = host.fileEditors.head
    extension shouldBe ".xml"
    config.fileTypeName shouldBe "XML"
    config.highlighter shouldBe defined
    config.completer shouldBe defined
    config.completionTriggers should contain ("<")
    host.problemHandlerSource shouldBe Some(XmlPlugin.PluginId)
    host.problemHandler shouldBe defined

  it should "hang a Format submenu off the Edit menu" in:
    val host = RecordingHost()
    new XmlPlugin().onLoad(host)

    host.menusAsked should contain ("Edit")
    host.submenus should contain ("Edit" -> "Format")
    host.items should contain allOf (
      "Format" -> "Pretty-print",
      "Format" -> "Re-indent"
    )

  it should "register the format commands without key bindings" in:
    val host = RecordingHost()
    new XmlPlugin().onLoad(host)

    host.editorActions should contain allOf ("xml.format" -> "", "xml.reindent" -> "")

  it should "run the format command when its menu line is activated" in:
    val host = RecordingHost()
    new XmlPlugin().onLoad(host)

    host.itemActions("Pretty-print").apply(ActionEvent(0L, ""))
    host.itemActions("Re-indent").apply(ActionEvent(0L, ""))
    host.ranCommands.toSeq shouldBe Seq("xml.format", "xml.reindent")

/**
 * A recording stand-in for the host: it records the menu and command wiring
 * the plugin asks of it, and throws for every facet the plugin must not use.
 */
private final class RecordingHost extends IdeHost:
  /** (extension, config) pairs registered with the editor framework. */
  val fileEditors = mutable.ArrayBuffer.empty[(String, EditorConfig)]

  /** (command id, key spec) pairs registered as editor actions. */
  val editorActions = mutable.ArrayBuffer.empty[(String, String)]

  /** Titles of the core menus asked for. */
  val menusAsked = mutable.ArrayBuffer.empty[String]

  /** (parent menu title, submenu title) pairs of submenus added. */
  val submenus = mutable.ArrayBuffer.empty[(String, String)]

  /** (menu title, item title) pairs of items added to any menu. */
  val items = mutable.ArrayBuffer.empty[(String, String)]

  /** The action listeners of the items added, keyed by item title. */
  val itemActions = mutable.Map.empty[String, ActionEvent => Unit]

  /** Command ids run so far — what a menu line's activation reaches. */
  val ranCommands = mutable.ArrayBuffer.empty[String]
  var problemHandler: Option[osui.ide.ProblemHandler] = None
  var problemHandlerSource: Option[String] = None

  val registry = CommandRegistry()
  override val dockableSurfaces = new osui.ide.DockableSurfaceRegistry

  // --- the facets the plugin uses ------------------------------------------------

  override def menu(title: String): Option[UiMenu] =
    menusAsked += title
    Some(RecordingMenu(title, this))

  override def registerView(provider: IdeViewProvider): Unit =
    unused("registerView")

  override def registerFileEditor(extension: String, config: EditorConfig): Unit =
    fileEditors += (extension -> config)

  override def registerEditorAction(
      id: String,
      keySpec: String,
      handler: FileEditor => Unit
  ): Unit =
    editorActions += (id -> keySpec)
    // As the core does, the command runs against the active editor; the
    // stand-in has none, so the handler records the run instead.
    registry.register(id, () => ranCommands += id)

  override def commands: CommandRegistry = registry

  // --- everything else: the plugin must not touch these ---------------------------

  override def menuBar: UiMenuBar = unused("menuBar")
  override def windows: Seq[IdeWindow] = unused("windows")
  override def activeWindow: Option[IdeWindow] = unused("activeWindow")
  override def openWindow(): IdeWindow = unused("openWindow")
  override def project: Option[Path] = unused("project")
  override def onProjectChanged(listener: Option[Path] => Unit): Unit =
    unused("onProjectChanged")
  override def settings: Settings = unused("settings")
  override def registerSettings(settings: Settings): Unit = unused("registerSettings")
  override def themes: Seq[Theme] = unused("themes")
  override def activeTheme: Theme = unused("activeTheme")
  override def registerThemeStore(store: ThemeStore): Unit = unused("registerThemeStore")
  override def editorConfig(path: Path): Option[EditorConfig] = unused("editorConfig")
  override def activeEditor: Option[FileEditor] = unused("activeEditor")
  override def openFile(path: Path): Unit = unused("openFile")
  override def panels: Seq[IdePanel] = unused("panels")
  override def registerPanel(panel: IdePanel): Unit = unused("registerPanel")
  override def showPanel(panel: IdePanel, window: IdeWindow): Unit = unused("showPanel")
  override def reportInfo(message: String): Unit = unused("reportInfo")
  override def reportError(message: String): Unit = unused("reportError")
  override def problems: Seq[IdeProblem] = unused("problems")
  override def reportProblem(problem: IdeProblem): Unit = unused("reportProblem")
  override def replaceProblems(source: String, documentId: String, problems: Seq[IdeProblem]): Unit =
    unused("replaceProblems")
  override def onProblemsChanged(listener: Seq[IdeProblem] => Unit): osui.common.Subscription =
    unused("onProblemsChanged")
  override def offProblemsChanged(subscription: osui.common.Subscription): Unit =
    unused("offProblemsChanged")
  override def clearProblems(source: String, documentId: String): Unit = unused("clearProblems")
  override def registerProblemHandler(source: String, handler: osui.ide.ProblemHandler): Unit =
    problemHandlerSource = Some(source)
    problemHandler = Some(handler)
  override def activateProblem(problem: IdeProblem): Unit = unused("activateProblem")

  private def unused(name: String): Nothing =
    throw new UnsupportedOperationException(s"the XML plugin must not use $name")

/** A menu stand-in: it records the items and submenus added to it. */
private final class RecordingMenu(menuTitle: String, host: RecordingHost) extends UiMenu:
  override def id: Long = 0L
  override def title: String = menuTitle
  override def title_=(s: String): Unit = ()
  override def items: Seq[UiMenuItem] = Nil

  override def addItem(itemTitle: String): UiMenuItem =
    host.items += (menuTitle -> itemTitle)
    RecordingItem(itemTitle, host)

  override def addSeparator(): UiMenuItem = RecordingItem("", host)

  override def addSubmenu(submenuTitle: String): UiMenu =
    host.submenus += (menuTitle -> submenuTitle)
    RecordingMenu(submenuTitle, host)

  override def addCheckItem(itemTitle: String, checked: Boolean): UiCheckMenuItem =
    throw new UnsupportedOperationException(s"the XML plugin must not add a check item")

  override def addRadioGroup(): UiMenuRadioGroup =
    throw new UnsupportedOperationException(s"the XML plugin must not add a radio group")

  override def addRadioItem(
      itemTitle: String,
      group: UiMenuRadioGroup,
      selected: Boolean
  ): UiRadioMenuItem =
    throw new UnsupportedOperationException(s"the XML plugin must not add a radio item")

  override def removeItem(item: UiMenuItem): Unit = ()
  override def dispose(): Unit = ()
  override def isDisposed: Boolean = false

/** A menu item stand-in: it records its activation listener. */
private final class RecordingItem(itemTitle: String, host: RecordingHost) extends UiMenuItem:
  override def id: Long = 0L
  override def title: String = itemTitle
  override def title_=(s: String): Unit = ()

  override def onAction(listener: ActionEvent => Unit): Subscription =
    host.itemActions += (itemTitle -> listener)
    Subscription(0L)

  override def offAction(sub: Subscription): Unit = ()
  override def setStandardAction(action: String): Unit = ()
  override def setKeyEquivalent(chars: String, modifiers: Int): Unit = ()
  override def dispose(): Unit = ()
  override def isDisposed: Boolean = false
