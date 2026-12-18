package osui.ide

import osui.common.Rectangle
import osui.common.SplitOrientation
import osui.ui.Autoresize
import osui.ui.FileChooser
import osui.ui.FolderChooser
import osui.ui.Label
import osui.ui.Mouse
import osui.ui.Panel
import osui.ui.SaveChooser
import osui.ui.SplitPane
import osui.ui.Stack
import osui.ui.Window

/**
 * An AIDE window — a native window whose content is a single [[SplitPane]]
 * filling it: the left pane carries the dockable panels (a drag strip on top,
 * the [[panelStack]] below), the right pane the [[editorTabs]] — a tab strip
 * above a stack of editor cards, one document per tab. Several windows can
 * be open at once, and a panel can be moved from one window's stack to
 * another's (see [[IdeApp.placePanel]]) — either through the panels' context
 * menus or by dragging the strip of a shown panel onto another window.
 *
 * The layout re-tiles itself: the split pane's autoresizing mask makes it
 * follow the window, the stacks' make them follow the divider and the panes,
 * and the strips' keep them pinned to their pane's top edge — resizing the
 * window or dragging the divider needs no explicit re-layout.
 *
 * The window also carries the hidden choosers its menu commands drive — the
 * file chooser (Open File…), the folder chooser (Open Project…) and the save
 * chooser (Save As…) — created invisible and shown on demand as modal panels.
 *
 * A window is created by the host ([[IdeApp.openWindow]]); its close event is
 * routed back to the host, which moves the window's panels out before the
 * window goes away.
 */
final class IdeWindow private[ide] (
    val window: Window,
    private[ide] val app: IdeApp,
    val id: Long
):
  // --- layout ---------------------------------------------------------------

  /** The split pane dividing the window into the panel area and the editor. */
  private[ide] val split: SplitPane =
    val s = SplitPane.create(window, IdeWindow.SplitArea, SplitOrientation.Horizontal)
    // The split fills the window and follows its resize.
    Autoresize.set(s, Autoresize.WidthSizable | Autoresize.HeightSizable)
    s

  /** The left pane: the drag strip on top, the panel stack below it. */
  private[ide] val leftPane: Panel = Panel.create(split, IdeWindow.LeftPaneArea)

  /** The right pane: the tabbed editors. */
  private[ide] val rightPane: Panel = Panel.create(split, IdeWindow.RightPaneArea)

  // Both panes are adopted before anything is built on them: re-tiling while a
  // single pane is present balloons it to the full width, and the adoption
  // re-tiles land the divider somewhere the panes do not agree on. Writing the
  // position the layout asks for once both panes are in pins pane, divider and
  // pane to the same numbers, so everything built below baselines a settled
  // split instead of one whose width never settles.
  split.add(leftPane)
  split.add(rightPane)
  split.dividerPosition = IdeWindow.LeftPaneArea.width

  /**
   * The drag strip: dragging it starts a session carrying the shown panel's
   * id (the host keeps [[dragStrip]]'s payload in sync), so a drop on another
   * window knows which panel to move. Pinned to the left pane's top edge.
   */
  private[ide] val dragStrip: Mouse = Mouse.create(leftPane, IdeWindow.StripArea)
  Autoresize.set(dragStrip, Autoresize.MinYMargin | Autoresize.WidthSizable)
  dragStrip.onDragEndedOutside(payload => app.tearOffSurface(payload))

  /** The stack hosting this window's docked panels, below the strip. */
  val panelStack: Stack =
    val s = Stack.create(leftPane, IdeWindow.PanelArea)
    // Creating the stack moves the divider a few points off the settled
    // position (probe-verified); re-writing it after the creation puts the
    // pane back where it was, so the stack's mask below baselines a pane and
    // a stack that agree and keep agreeing as the window resizes.
    split.dividerPosition = IdeWindow.LeftPaneArea.width
    // The stack fills the left pane and follows the divider.
    Autoresize.set(s, Autoresize.WidthSizable | Autoresize.HeightSizable)
    s

  // A window with no panel of its own shows a placeholder card, so the stack
  // is never empty (an empty stack shows nothing at all). The label is built
  // inside the stack and then adopted as a card — the stack's adoption gives it
  // the fill mask that makes it a switchable card.
  val placeholder: Label = Label.create("No panel", panelStack, IdeWindow.PanelArea)
  panelStack.add(placeholder)
  panelStack.selectedIndex = 0

  /**
   * This window's tabbed editors: the tab strip pinned to the right pane's top
   * edge above the stack of editor cards — one [[FileEditor]] per tab, each
   * with its own text area, dirty flag, file type configuration and
   * autocomplete popup. The host opens the window's first untitled document
   * ([[IdeApp.openWindow]]); the tabs are the documents the window shows.
   */
  val editorTabs: EditorTabs =
    val tabs = new EditorTabs(this)
    // Creating the stack moves the divider a few points off the settled
    // position (the same probe-verified shift the panel stack's creation
    // carries); re-writing it after the creation puts the pane back where it
    // was, so everything built below baselines a settled split.
    split.dividerPosition = IdeWindow.LeftPaneArea.width
    tabs

  /** The window's own name, without an open file's name in front of it — what
    * [[refreshTitle]] prefixes the file name to. */
  private val baseTitle: String = window.title

  /**
   * Re-derive the window's title from the active tab's open file: the file's
   * name in front of the window's own name while the active tab holds one, the
   * window's name alone when it does not — so the title bar always says what
   * is being edited. The move menus name windows by their title, so they
   * follow too.
   */
  private[ide] def refreshTitle(): Unit =
    window.title = editorTabs.active.flatMap(_.path) match
      case Some(file) => s"${file.getFileName} — $baseTitle"
      case None       => baseTitle
    app.rebuildMoveMenus()

  // The hidden choosers the menu commands drive; their picks route to the
  // host, which does the actual work (open a file, set the project, save as).
  val fileChooser: FileChooser = FileChooser.create(window, IdeWindow.ChooserArea)
  val folderChooser: FolderChooser = FolderChooser.create(window, IdeWindow.ChooserArea)
  val saveChooser: SaveChooser = SaveChooser.create(window, IdeWindow.ChooserArea)

  // The choosers are buttons whose only job is to raise their modal panel;
  // they stay out of the window until a menu command shows one.
  fileChooser.setVisible(false)
  folderChooser.setVisible(false)
  saveChooser.setVisible(false)

  fileChooser.onFileChosen(e => app.fileChosen(this, e.path))
  folderChooser.onFileChosen(e => app.projectChosen(this, e.path))
  saveChooser.onFileChosen(e => app.saveAsChosen(this, e.path))

  // The host routes the close: panels move out before the window goes away.
  window.onClose(() => app.windowClosed(this))

  // A supported surface dropped on this window is transferred by the host;
  // unsupported payloads are ignored.
  window.onDrop(payload => app.panelDropped(this, payload))

  // --- window pass-throughs --------------------------------------------------

  def title: String = window.title
  def title_=(s: String): Unit = window.title = s

  /** Show the window, centred and made key/frontmost if possible. */
  def open(): Unit = window.open()

  /** Bring the window forward without necessarily making it key. */
  def show(): Unit = window.show()

  /** Hide the window without destroying it. */
  def hide(): Unit = window.hide()

  /** Whether the window is currently on screen. */
  def isVisible: Boolean = window.isVisible

  /** Close and release the window; the host routes its close event. */
  def close(): Unit = window.close()

  /** Whether the window is the active one. */
  def isActive: Boolean = window.isActive

  /** Make the window active. */
  def activate(): Unit = window.activate()

  /** The panels docked in this window, in placement order. */
  def panels: Seq[IdePanel] = app.panels.filter(_.window.contains(this))

  /** The position of the split pane's divider, from the left edge. */
  private[ide] def dividerPosition: Int = split.dividerPosition

  /**
   * Present this window as a panel-only host. The split's panel side fills
   * the window and the editor side is hidden, so detaching a file tree does
   * not manufacture a second editor workspace.
   */
  private[ide] def showPanelsOnly(): Unit =
    rightPane.setVisible(false)
    split.dividerPosition = math.max(1, window.bounds.width - 1)

  /** Expand the editor area when a document tab is moved into a panel-only window. */
  private[ide] def showEditors(): Unit =
    if !rightPane.isVisible then
      rightPane.setVisible(true)
      split.dividerPosition = IdeWindow.LeftPaneArea.width

  /** Present only surfaces that remain in this window after a transfer or close. */
  private[ide] def reconcileSurfacePresentation(): Unit =
    if editorTabs.count == 0 && panels.nonEmpty then showPanelsOnly()
    else if editorTabs.count == 0 || rightPane.isVisible then ()
    else showEditors()

  /** Editor card bounds within the right pane, below its tab strip. */
  private[ide] def editorArea: Rectangle =
    val pane = rightPane.bounds
    Rectangle(0, 0, pane.width, math.max(0, pane.height - IdeWindow.TabHeight))

  /** Tab strip bounds within the right pane, pinned to its top edge. */
  private[ide] def tabArea: Rectangle =
    val pane = rightPane.bounds
    Rectangle(
      0,
      math.max(0, pane.height - IdeWindow.TabHeight),
      pane.width,
      IdeWindow.TabHeight
    )

  private[ide] def dispose(): Unit =
    rightPane.dispose()
    split.dispose()
    window.dispose()

  override def toString: String = s"IdeWindow($id, '${title}')"

object IdeWindow:
  /** The window's size when created. */
  private[ide] val WindowWidth = 1000
  private[ide] val WindowHeight = 700

  /** The drag strip's height at the top of the panel area. */
  private[ide] val StripHeight = 24

  /** The tab strip's height at the top of the right pane. */
  private[ide] val TabHeight = 28

  /** The split pane's frame: it fills the window. */
  private[ide] val SplitArea = Rectangle(0, 0, WindowWidth, WindowHeight)

  /** The left pane's frame inside the split: the panel area. */
  private[ide] val LeftPaneArea = Rectangle(0, 0, 280, WindowHeight)

  /** The right pane's frame inside the split: the tabbed editors. */
  private[ide] val RightPaneArea = Rectangle(280, 0, WindowWidth - 280, WindowHeight)

  /** The drag strip's frame inside the left pane: pinned to its top edge. */
  private[ide] val StripArea = Rectangle(0, WindowHeight - StripHeight, 280, StripHeight)

  /** The panel stack's frame inside the left pane, below the strip. */
  private[ide] val PanelArea = Rectangle(0, 0, 280, WindowHeight - StripHeight)

  /** The choosers are buttons that never show; a token frame keeps them out
    * of the way until their panel is opened on demand. */
  private[ide] val ChooserArea = Rectangle(0, 0, 8, 8)

  /** The autocomplete popup's resting frame; it is repositioned when shown. */
  private[ide] val PopupArea = Rectangle(0, 0, 8, 8)