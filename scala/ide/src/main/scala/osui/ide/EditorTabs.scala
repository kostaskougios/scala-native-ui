package osui.ide

import osui.common.VerticalAlignment
import osui.ui.Autoresize
import osui.ui.Label
import osui.ui.ListBox
import osui.ui.Panel
import osui.ui.Stack
import osui.ui.TabStrip
import osui.ui.TextArea

import java.nio.file.Path
import java.util.concurrent.atomic.AtomicLong
import scala.collection.mutable
import scala.util.Try

/**
 * The window's tabbed editors — a [[TabStrip]] of the open documents' names,
 * pinned to the right pane's top edge, above a [[Stack]] of editor cards: one
 * [[FileEditor]] per tab, each with its own text area, dirty flag, file type
 * configuration, highlighting and autocomplete popup.
 *
 * Opening a file opens it in a new tab; a file already open is focused by
 * selecting its existing tab, never duplicated. The tab at index `i` is the
 * stack's card `i + 1` — the stack's first card is the placeholder shown
 * while no tab is open, mirroring the panel stack's placeholder, so the stack
 * is never empty.
 *
 * The tab labels are derived from the documents: the file's name ("Untitled"
 * while none), marked while the document is dirty. A document move (open,
 * edit, save, close) re-derives them — the strip's list is rewritten only
 * when a label actually moved, because replacing the list re-selects its
 * first tab. The window's title follows the active tab, as the host reads it
 * back whenever the active document moves.
 *
 * Threading: the host re-skins from its theme thread, so the tab list is
 * guarded by this object's monitor and [[editors]] answers a snapshot; the
 * native writes marshal themselves to the main queue.
 */
final class EditorTabs private[ide] (
    private[ide] val window: IdeWindow,
    private[ide] val pane: WorkspacePane,
    private[ide] val container: Panel
) extends DockableSurface:
  import EditorTabs.*

  private[ide] val groupId: Long = EditorTabs.nextGroupId()
  override def surfaceId: String = s"${IdeApp.EditorGroupPayloadPrefix}$groupId"
  override def surfaceTitle: String = "Editor"
  override def surfaceKind: DockableSurfaceKind = DockableSurfaceKind.EditorGroup

  // --- layout ---------------------------------------------------------------

  /** The stack of editor cards below the strip; it fills what is left. */
  private[ide] val stack: Stack =
    val s = Stack.create(container, editorArea)
    Autoresize.set(s, Autoresize.WidthSizable | Autoresize.HeightSizable)
    s

  /** The tab strip, added after the stack so it stays frontmost for clicks. */
  private[ide] val strip: TabStrip =
    val t = TabStrip.create(Nil, container, tabArea)
    t.setClosable(true)
    t.verticalAlignment = VerticalAlignment.Center
    // The strip follows the pane's width and stays pinned to its top edge —
    // the same mask as the pane's view strip.
    Autoresize.set(t, Autoresize.WidthSizable | Autoresize.MinYMargin)
    t.onDragEndedOutside(payload => window.app.tearOffSurface(payload))
    t

  // A window with no open tab shows a placeholder card, so the stack is never
  // empty (an empty stack shows nothing at all) — the same pattern the panel
  // stack follows. The label is built inside the stack and then adopted as a
  // card.
  private val placeholder: Label =
    Label.create(PlaceholderText, stack, editorArea)
  stack.add(placeholder)
  stack.selectedIndex = 0

  /** The open tabs in order; the tab at index `i` is the stack's card `i + 1`.
    */
  private val tabs = mutable.ArrayBuffer.empty[FileEditor]

  private def editorArea: osui.common.Rectangle =
    val bounds = container.bounds
    osui.common.Rectangle(
      0,
      0,
      bounds.width,
      math.max(0, bounds.height - IdeWindow.TabHeight)
    )

  private def tabArea: osui.common.Rectangle =
    val bounds = container.bounds
    osui.common.Rectangle(
      0,
      math.max(0, bounds.height - IdeWindow.TabHeight),
      bounds.width,
      IdeWindow.TabHeight
    )

  private[ide] def retile(): Unit =
    val bounds = container.bounds
    stack.setBounds(editorArea)
    strip.setBounds(tabArea)

  // A user pick drives the card and the title; every programmatic selection
  // lands on the same path, a programmatic write being silent.
  strip.onSelectionChanged: evt =>
    window.setActivePane(pane)
    selectTab(evt.selectedIndex)
  strip.onCloseRequested: () =>
    active.foreach: editor =>
      if !editor.isDirty || editor.confirmDiscard() then close(editor)

  // --- tabs -----------------------------------------------------------------

  /** The open editors in tab order — a snapshot, safe to walk off the UI
    * thread (the host re-skins from its theme thread). */
  def editors: Seq[FileEditor] = synchronized(tabs.toSeq)

  /** The active tab's editor, when a tab is open. */
  def active: Option[FileEditor] =
    val index = strip.selectedIndex
    synchronized(if index >= 0 && index < tabs.length then Some(tabs(index)) else None)

  /** The number of open tabs. */
  def count: Int = synchronized(tabs.length)

  /** Whether this group already holds `path`. */
  private[ide] def hasFile(path: Path): Boolean = synchronized(tabs.exists(holds(_, path)))

  /** Select a tab by saved index, leaving the current selection if invalid. */
  private[ide] def selectIndex(index: Int): Unit = synchronized:
    if index >= 0 && index < tabs.length then selectTab(index)

  /** Remove an editor from this window without disposing its widgets. */
  private[ide] def removeForTransfer(editor: FileEditor): Boolean = synchronized:
    val index = tabs.indexOf(editor)
    if index < 0 then false
    else
      editor.hidePopup()
      tabs.remove(index)
      stack.remove(editor.textArea)
      relabel()
      if tabs.isEmpty then
        stack.selectedIndex = 0
        window.refreshTitle()
      else
        selectTab(math.min(index, tabs.length - 1))
      true

  /** Adopt an editor transferred from another window and select it. */
  private[ide] def acceptTransfer(editor: FileEditor): Unit = synchronized:
    pane.activateEditors()
    stack.add(editor.textArea)
    tabs += editor
    window.app.surfaceRegistry.register(editor)
    editor.onChanged = () => relabel()
    relabel()
    selectTab(tabs.length - 1)

  /** Open a new untitled tab and make it the active one. */
  def openNew(): FileEditor = synchronized:
    pane.activateEditors()
    val editor = newTab()
    tabs += editor
    relabel()
    selectTab(tabs.length - 1)
    editor

  /**
   * Open `path` in a tab of its own — or focus the tab already holding it, so
   * a file is never open twice. A file that cannot be read is reported and
   * leaves no tab behind.
   */
  def openOrFocus(path: Path): FileEditor = synchronized:
    pane.activateEditors()
    tabs.find(holds(_, path)) match
      case Some(editor) =>
        selectTab(tabs.indexOf(editor))
        editor
      case None =>
        val editor = newTab()
        editor.loadFile(path)
        if editor.path.isDefined then
          tabs += editor
          relabel()
          selectTab(tabs.length - 1)
        else
          // The failure is reported; the half-open tab is dropped again.
          discard(editor)
        editor

  /**
   * Close `editor`'s tab: the neighbouring tab becomes the active one, or the
   * placeholder when it was the last. Unsaved changes are the caller's to
   * confirm first (the Close File command does).
   */
  def close(editor: FileEditor): Unit = synchronized:
    val index = tabs.indexOf(editor)
    if index >= 0 then
      tabs.remove(index)
      window.app.surfaceRegistry.unregister(editor.surfaceId)
      discard(editor)
      relabel()
      if tabs.isEmpty then
        // The placeholder takes the pane back; the strip selects nothing.
        stack.selectedIndex = 0
        window.refreshTitle()
        window.reconcileSurfacePresentation()
      else
        selectTab(math.min(index, tabs.length - 1))

  /**
   * Close the untitled tab, when one is open and clean — the route a fresh
   * window's file open takes when the file takes the window over from the
   * empty document it booted with.
   */
  def removeUntitled(): Unit = synchronized:
    tabs.find(ed => ed.path.isEmpty && !ed.isDirty).foreach(close)

  /** Dispose this group after every editor card has been transferred out. */
  private[ide] def disposeEmpty(): Unit = synchronized:
    require(tabs.isEmpty, "an editor group can only be disposed after its tabs move")
    container.dispose()

  // --- internals ---------------------------------------------------------------

  /** Build a tab's widgets — the text area and the autocomplete popup —
    * without opening a document or selecting anything. */
  private def newTab(): FileEditor =
    // The text area is created in the stack and adopted as its card: the
    // adoption is what gives it the fill mask and hides it until shown.
    val area = TextArea.create("", stack, editorArea)
    stack.add(area)
    // The popup floats over the window (not over the cards), created after
    // the split so it stays frontmost when shown.
    val popup = ListBox.create(Nil, window.window, IdeWindow.PopupArea)
    popup.setVisible(false)
    val editor = FileEditor(window, area, popup)
    window.app.surfaceRegistry.register(editor)
    // The tab label and the window's title are derived from the document:
    // every move of its file or dirty flag re-derives them.
    editor.onChanged = () => relabel()
    editor

  /** Make the tab at `index` the shown one: its card, the strip's mark and
    * the window's title. */
  private def selectTab(index: Int): Unit =
    // Leaving a tab dismisses its popup: the popups float over the window,
    // so the one a switched-away tab left open would otherwise hang over the
    // new document.
    tabs.foreach(_.hidePopup())
    if index >= 0 && index < tabs.length then
      window.setActivePane(pane)
      strip.selectedIndex = index
      stack.selectedIndex = index + 1
      window.refreshTitle()

  /** Detach `editor`'s card and release its widgets. */
  private def discard(editor: FileEditor): Unit =
    stack.remove(editor.textArea)
    editor.discard()

  /** Whether `editor` holds `path` — the same file, however spelled. */
  private def holds(editor: FileEditor, path: Path): Boolean =
    editor.path.exists(normalized(_) == normalized(path))

  private def normalized(path: Path): Path =
    Try(path.toRealPath()).getOrElse(Try(path.toAbsolutePath.normalize).getOrElse(path))

  /** Re-derive the strip's labels from the open documents, rewriting the list
    * only when a label actually moved — replacing the list re-selects its
    * first tab, so a rewrite per keystroke would keep jumping the selection
    * back. The selected tab is restored across a rewrite. */
  private def relabel(): Unit =
    val labels = tabs.map(labelOf).toSeq
    strip.setDragPayloads(tabs.map(window.app.editorDragPayload).toSeq)
    if !labels.sameElements(strip.tabs) then
      val keep = strip.selectedIndex
      strip.setTabs(labels)
      if keep >= 0 && keep < labels.length then strip.selectedIndex = keep

  /** A tab's label: the document's file name — "Untitled" while it has none —
    * marked while the document is dirty. */
  private def labelOf(editor: FileEditor): String =
    val name = editor.path.map(_.getFileName.toString).getOrElse(UntitledText)
    if editor.isDirty then s"$DirtyMarker $name" else name

object EditorTabs:
  private val groupIdCounter = new AtomicLong(0L)
  private[ide] def nextGroupId(): Long = groupIdCounter.incrementAndGet()

  /** The label the placeholder card carries while no tab is open. */
  private[ide] val PlaceholderText = "No file open"

  /** The label an untitled document's tab carries. */
  private[ide] val UntitledText = "Untitled"

  /** The mark a dirty document's tab label carries. */
  private[ide] val DirtyMarker = "●"