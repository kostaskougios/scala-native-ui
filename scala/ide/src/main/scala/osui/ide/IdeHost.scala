package osui.ide

import osui.common.UiMenu
import osui.common.UiMenuBar
import osui.common.Subscription

import java.nio.file.Path

/**
 * The host facade — everything a plugin may ask of or contribute to the IDE.
 * The core implements it ([[IdeApp]]); a plugin receives it in
 * [[IdePlugin.onLoad]] and never sees the implementation.
 *
 * What a plugin can do:
 *   - contribute menus: whole top-level menus through [[menuBar]], submenus of
 *     the core menus through [[menu]] (the XML plugin's "Format" submenu under
 *     Edit, for instance);
 *   - open windows and read the window list ([[openWindow]], [[windows]]);
 *   - react to the open project ([[project]], [[onProjectChanged]]);
 *   - read settings ([[settings]]) and replace the settings backend
 *     ([[registerSettings]], which the `ide-settings` plugin does);
 *   - register commands and their key bindings ([[commands]]);
 *   - register file types with the editor framework ([[registerFileEditor]])
 *     and open files ([[openFile]]);
 *   - register view actions ([[registerView]]) and reveal a panel in a chosen
 *     window ([[showPanel]]);
 *   - dock panels ([[registerPanel]]) — the file tree plugin's panel, for
 *     instance;
 *   - report to Output ([[reportInfo]], [[reportError]]) or publish diagnostics
 *     for the shared Problems view ([[reportProblem]], [[replaceProblems]]).
 */
trait IdeHost:
  // --- dockable surfaces ---------------------------------------------------

  /** Registry of panels and editor documents available for window transfer. */
  def dockableSurfaces: DockableSurfaceRegistry

  // --- menus ---------------------------------------------------------------

  /** The application menu bar; plugins add top-level menus to it. */
  def menuBar: UiMenuBar

  /**
   * A core menu by title ("File", "Edit"), for a plugin to hang a submenu off
   * — `host.menu("Edit").map(_.addSubmenu("Format"))`.
   */
  def menu(title: String): Option[UiMenu]

  /** Register a view action in the View menu. */
  def registerView(provider: IdeViewProvider): Unit

  // --- windows -------------------------------------------------------------

  /** The open windows, in creation order. */
  def windows: Seq[IdeWindow]

  /** The window new work lands in — the last opened, until another takes over. */
  def activeWindow: Option[IdeWindow]

  /** Create, lay out and open a new window; docks any undocked panels in it. */
  def openWindow(): IdeWindow

  // --- project -------------------------------------------------------------

  /** The open project's directory, when one is open. */
  def project: Option[Path]

  /**
   * Register a listener fired when the project changes — opened, replaced or
   * (in future) closed — carrying the new directory or `None`. Plugins use it
   * to refresh (the file tree) or to re-detect (the git menu).
   */
  def onProjectChanged(listener: Option[Path] => Unit): Unit

  // --- settings ------------------------------------------------------------

  /** The settings backend in force — the in-memory default until a plugin
    * replaces it. */
  def settings: Settings

  /** Replace the settings backend (the `ide-settings` plugin's YAML store). */
  def registerSettings(settings: Settings): Unit

  // --- themes ----------------------------------------------------------------

  /**
   * Every theme the IDE knows: the built-ins ([[Theme.builtIns]]) followed by
   * the registered [[ThemeStore]]'s themes, a store theme replacing a built-in
   * of the same id.
   */
  def themes: Seq[Theme]

  /** The theme in force — the one the `theme` settings key names, falling back
    * to [[Theme.System]] when the key is absent or names no known theme. */
  def activeTheme: Theme

  /**
   * Replace the theme store (the `ide-settings` plugin's store of the files
   * under `~/.aide/themes`). The built-ins remain listed regardless.
   */
  def registerThemeStore(store: ThemeStore): Unit

  // --- commands ------------------------------------------------------------

  /** The command registry: commands, key bindings and their dispatch. */
  def commands: CommandRegistry

  // --- editor framework ----------------------------------------------------

  /**
   * Register a file type: `extension` (with or without the leading dot) maps
   * to `config` — the highlighting rules and autocomplete source the editor
   * uses for files of that type.
   */
  def registerFileEditor(extension: String, config: EditorConfig): Unit

  /** The editor configuration for `path`'s extension, when one is registered. */
  def editorConfig(path: Path): Option[EditorConfig]

  /** The active tab's editor of the active window, when one is open. */
  def activeEditor: Option[FileEditor]

  /**
   * Register a pluggable editor action: `id` names the command, `keySpec` its
   * default key binding (empty for a menu-only action), and `handler` runs
   * against the active editor when the command is invoked. The action is an
   * ordinary command in the registry, so a keys table can rebind it like any
   * other; an action that should show in a menu adds its own item through the
   * menu APIs, and one that should show on right-click attaches a context
   * menu to the editor's text area ([[FileEditor.textArea]]).
   */
  def registerEditorAction(id: String, keySpec: String, handler: FileEditor => Unit): Unit

  /**
   * Open `path` in a tab of the active window (opening one when needed) — a
   * file already open is focused by selecting its tab, never duplicated.
   */
  def openFile(path: Path): Unit

  /**
   * Open a file activated from `sourcePanel`, choosing the nearest editor view
   * in that panel's window. Hosts without pane support fall back to `openFile`.
   */
  def openFile(path: Path, sourcePanel: IdePanel): Unit = openFile(path)

  // --- panels --------------------------------------------------------------

  /** Every registered panel, docked or not, in registration order. */
  def panels: Seq[IdePanel]

  /**
   * Register a panel — docked straight away when a window is open, otherwise
   * in the next one. The window manager moves panels between windows.
   */
  def registerPanel(panel: IdePanel): Unit

  /** Move a registered panel into `window` and make it the selected panel. */
  def showPanel(panel: IdePanel, window: IdeWindow): Unit

  // --- output --------------------------------------------------------------

  /** Report an informational message to the output panel. */
  def reportInfo(message: String): Unit

  /** Report an error to the output panel — never throws, whatever the cause. */
  def reportError(message: String): Unit

  // --- problems ------------------------------------------------------------

  /** Current diagnostics in registration order, across all plugins. */
  def problems: Seq[IdeProblem]

  /** Add one persistent diagnostic. */
  def reportProblem(problem: IdeProblem): Unit

  /** Replace one plugin's diagnostics for a document (empty clears them). */
  def replaceProblems(source: String, documentId: String, problems: Seq[IdeProblem]): Unit

  /** Subscribe to the complete current problem list; the listener fires now. */
  def onProblemsChanged(listener: Seq[IdeProblem] => Unit): Subscription

  /** Remove a Problems view listener. */
  def offProblemsChanged(subscription: Subscription): Unit

  /** Remove all diagnostics reported by `source` for `documentId`. */
  def clearProblems(source: String, documentId: String): Unit

  /** Register the plugin that owns `source` to handle activated Problems rows. */
  def registerProblemHandler(source: String, handler: ProblemHandler): Unit

  /** Route an activated Problems row back to its source plugin. */
  def activateProblem(problem: IdeProblem): Unit
