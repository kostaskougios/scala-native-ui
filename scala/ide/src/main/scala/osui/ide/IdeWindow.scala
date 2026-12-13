package osui.ide

import osui.common.Rectangle
import osui.ui.FileChooser
import osui.ui.FolderChooser
import osui.ui.Label
import osui.ui.ListBox
import osui.ui.SaveChooser
import osui.ui.Stack
import osui.ui.TextArea
import osui.ui.Window

/**
 * An AIDE window — a native window with the IDE's two regions: a panel stack
 * on the left, where the dockable panels live, and the [[editor]] filling the
 * rest. Several windows can be open at once, and a panel can be moved from one
 * window's stack to another's (see [[IdeApp.placePanel]]).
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
  /** The stack hosting this window's docked panels, filling the left region. */
  val panelStack: Stack = Stack.create(window, IdeWindow.PanelArea)

  // A window with no panel of its own shows a placeholder card, so the stack
  // is never empty (an empty stack shows nothing at all). The label is built
  // inside the stack and then adopted as a card — the stack's own adoption is
  // what makes it a switchable card rather than a plain subview.
  val placeholder: Label = Label.create("No panel", panelStack, IdeWindow.PanelArea)
  panelStack.add(placeholder)
  panelStack.selectedIndex = 0

  /**
   * This window's editor: the text area plus the autocomplete popup list box
   * it positions near the caret.
   */
  val editor: FileEditor =
    val area = TextArea.create("", window, IdeWindow.EditorArea)
    val popup = ListBox.create(Nil, window, IdeWindow.PopupArea)
    popup.setVisible(false)
    FileEditor(this, area, popup)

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

  private[ide] def dispose(): Unit = window.dispose()

  override def toString: String = s"IdeWindow($id, '${title}')"

object IdeWindow:
  /** The window's size when created. */
  private[ide] val WindowWidth = 1000
  private[ide] val WindowHeight = 700

  /** The left region: the panel stack. */
  private[ide] val PanelArea = Rectangle(0, 0, 280, WindowHeight)

  /** The rest of the window: the editor. */
  private[ide] val EditorArea = Rectangle(280, 0, WindowWidth - 280, WindowHeight)

  /** The choosers are buttons that never show; a token frame keeps them out
    * of the way until their panel is opened on demand. */
  private[ide] val ChooserArea = Rectangle(0, 0, 8, 8)

  /** The autocomplete popup's resting frame; it is repositioned when shown. */
  private[ide] val PopupArea = Rectangle(0, 0, 8, 8)