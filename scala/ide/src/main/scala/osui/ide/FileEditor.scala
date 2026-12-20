package osui.ide

import osui.common.KeyEvent
import osui.common.Rectangle
import osui.ui.Alert
import osui.ui.ListBox
import osui.ui.Reparent
import osui.ui.TextArea

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicLong
import scala.util.Failure
import scala.util.Success
import scala.util.Try
import scala.util.control.NonFatal

/**
 * The editor widget — a powerful text editor built on a [[TextArea]]: text
 * get/set with a dirty flag, open/save of files, the syntax-highlighting
 * engine, the autocomplete popup and the key-binding dispatch.
 *
 * One editor lives per open tab ([[EditorTabs]]). The editor's file type —
 * and with it the highlighting rules and the autocomplete source — comes from
 * the file type registry: the configuration the host looked up for the open
 * file's extension ([[IdeApp.registerFileEditor]]).
 *
 * Highlighting is re-derived on every text change: the whole document is first
 * cleared of highlighting (which restores the default drawing — a forced
 * foreground colour would fight the surface it sits on), then the
 * highlighter's spans are applied — so highlighting survives edits by
 * construction.
 *
 * The window's title follows the open file: the file's name sits in front of
 * the window's own name while the editor holds one, so the title bar always
 * says what is being edited.
 *
 * Autocomplete pops up when a trigger character is typed (or the
 * `editor.complete` command runs): the provider's candidates, filtered by the
 * word being typed, are listed in a list box positioned from the caret's
 * screen rectangle. Enter or Tab inserts the selection, Escape dismisses, and
 * typing keeps filtering. Keys are dispatched in this order: the popup (when
 * open) swallows accept/dismiss, then the command registry runs whatever the
 * key is bound to, then the key falls through to the text area.
 */
final class FileEditor private[ide] (
    private[ide] var window: IdeWindow,
    private[ide] val area: TextArea,
    private[ide] val popup: ListBox
) extends DockableSurface:
  private[ide] val id: Long = FileEditor.nextId()

  override def surfaceId: String = s"${IdeApp.TabPayloadPrefix}${id}"
  override def surfaceTitle: String =
    path.map(_.getFileName.toString).getOrElse(EditorTabs.UntitledText)
  override def surfaceKind: DockableSurfaceKind = DockableSurfaceKind.Editor

  /**
   * The text area the editor is built on — what a plugin attaches its own
   * context menu to (an editor action's right-click entry), or reads the raw
   * selection and caret from.
   */
  def textArea: TextArea = area

  /**
   * Called whenever the document's file or dirty flag moves — the tab label
   * and the window's title are derived from them, so the tabs manager hangs
   * its re-derivation off this hook.
   */
  private[ide] var onChanged: (() => Unit) | Null = null

  /** The file the editor holds, when it was opened or saved from one. */
  private var filePath: Option[Path] = None

  /** Whether the document has unsaved changes. */
  private var dirty: Boolean = false

  /** Suppresses the dirty flag and the popup while the editor writes itself. */
  private var programmatic: Boolean = false

  /** Whether the autocomplete popup is showing. */
  private var popupOpen: Boolean = false

  /** The file type configuration in force, from the host's registry. */
  private var config: Option[EditorConfig] = None
  private var diagnosticsSource: Option[String] = None

  // --- wiring ---------------------------------------------------------------

  area.onTextChanged(_ => textChanged())
  area.onKeyDown(e => handleKey(e))
  // A click on a candidate accepts it; the list box may have taken focus from
  // the text area, so the editor takes it back after the insertion.
  popup.onSelectionChanged(_ => if popupOpen then acceptPopup())

  // --- document -------------------------------------------------------------

  /** The file the editor holds, when it has one. */
  def path: Option[Path] = filePath

  /** Whether the document has unsaved changes. */
  def isDirty: Boolean = dirty

  /** The document's text. */
  def text: String = area.text

  /**
   * Replace the document's text — a programmatic edit (a plugin reformatting
   * the document, say), counted as a user change: the dirty flag is set.
   */
  def text_=(s: String): Unit =
    programmatic = true
    try area.text = s
    finally programmatic = false
    markDirty(true)
    rehighlight()
    refreshProblems()
    window.app.documentChanged(this)

  /** Restore a session snapshot without turning a clean document dirty. */
  private[ide] def restoreText(s: String, isDirty: Boolean): Unit =
    programmatic = true
    try area.text = s
    finally programmatic = false
    dirty = isDirty
    rehighlight()
    refreshProblems()
    fireChanged()

  /** The registered file type's name, when the open file has one. */
  def fileTypeName: Option[String] = config.map(_.fileTypeName)

  /**
   * Load `file` into the editor. A file that cannot be read is reported and
   * the editor is left as it was.
   */
  def loadFile(file: Path): Unit =
    val shared = window.app.editorForPath(file, this).map(editor => (editor.text, editor.isDirty))
    val loaded = shared match
      case Some(document) => Success(document)
      case None => Try(Files.readString(file, StandardCharsets.UTF_8)).map(_ -> false)
    loaded match
      case Success((content, wasDirty)) =>
        programmatic = true
        try
          area.text = content
          filePath = Some(file)
          dirty = wasDirty
        finally programmatic = false
        clearProblems()
        config = window.app.editorConfig(file)
        hidePopup()
        rehighlight()
        refreshProblems()
        window.refreshTitle()
        window.app.documentChanged(this)
        // The document moved to a new file: the tab label follows.
        fireChanged()
      case Failure(t) =>
        window.app.reportError(s"could not open $file: ${describe(t)}")

  /**
   * Write the document to its file; `false` when there is no file or the write
   * fails (the failure is reported).
   */
  def save(): Boolean =
    filePath match
      case Some(file) =>
        Try(Files.writeString(file, area.text, StandardCharsets.UTF_8)) match
          case Success(_) =>
            markDirty(false)
            window.app.documentChanged(this)
            window.app.reportInfo(s"saved $file")
            true
          case Failure(t) =>
            window.app.reportError(s"could not save $file: ${describe(t)}")
            false
      case None => false

  /**
   * Write the document to `file` and make it the editor's file — the Save As…
   * path. The file type is re-looked-up for the new extension.
   */
  def saveAs(file: Path): Boolean =
    Try(Files.writeString(file, area.text, StandardCharsets.UTF_8)) match
      case Success(_) =>
        filePath = Some(file)
        dirty = false
        clearProblems()
        config = window.app.editorConfig(file)
        rehighlight()
        refreshProblems()
        window.refreshTitle()
        window.app.documentChanged(this)
        window.app.reportInfo(s"saved $file")
        // The document moved to a new file: the tab label follows.
        fireChanged()
        true
      case Failure(t) =>
        window.app.reportError(s"could not save $file: ${describe(t)}")
        false

  /**
   * Confirm discarding unsaved changes: save-and-continue / discard / cancel.
   * `true` when the document may go on (saved, or discarded); a failed save
   * answers `false`.
   */
  private[ide] def confirmDiscard(): Boolean =
    val what = filePath.map(_.toString).getOrElse("the untitled document")
    val alert = Alert.create(
      "Unsaved changes",
      Seq("Save and Continue", "Discard", "Cancel"),
      s"$what has unsaved changes. Save before continuing?"
    )
    alert.exec() match
      case 0 => save()
      case 1 => true
      case _ => false

  /**
   * Move the dirty flag, reporting the move when it moved — the tab's mark
   * follows it, and a keystroke on an already-dirty document reports nothing.
   */
  private def markDirty(value: Boolean): Unit =
    if dirty != value then
      dirty = value
      fireChanged()

  /** Report a document move to the tabs manager, when one is listening. */
  private def fireChanged(): Unit =
    val hook = onChanged
    if hook != null then hook()

  /**
   * Release the editor's widgets — called once the tab's card has been
   * detached from the stack (the tabs manager drops a tab this way).
   */
  private[ide] def discard(): Unit =
    clearProblems()
    hidePopup()
    popup.dispose()
    area.dispose()

  // --- keys ------------------------------------------------------------------

  /**
   * Handle a key press: the popup (when open) swallows accept and dismiss,
   * then the command registry gets the key, then the text area sees it.
   */
  private[ide] def handleKey(e: KeyEvent): Unit =
    if popupOpen then
      if isAccept(e) then acceptPopup()
      else if isDismiss(e) then hidePopup()
      // any other key falls through to the text area; the edit re-filters
    else
      window.app.commands.keyDispatch(e)

  /** Enter or Tab accepts the popup's selection. */
  private def isAccept(e: KeyEvent): Boolean =
    e.key == "\r" || e.key == "\t" || e.keyCode == 36 || e.keyCode == 76 || e.keyCode == 48

  /** Escape dismisses the popup. */
  private def isDismiss(e: KeyEvent): Boolean =
    e.key == "\u001b" || e.keyCode == 53

  // --- highlighting -----------------------------------------------------------

  /**
   * Re-derive the highlighting: clear the whole document of highlighting —
   * which restores the default drawing and drops any stale highlight — then
   * apply the highlighter's spans. Called on every text change and whenever
   * the file type changes.
   */
  private[ide] def rehighlight(): Unit =
    val text = area.text
    val len = text.length
    if len > 0 then
      area.clearHighlighting(0, len)
      config.flatMap(_.highlighter).foreach { highlighter =>
        highlighter.highlight(text).foreach { span =>
          val from = math.max(0, span.range.start)
          val to = math.min(len, span.range.end)
          if to > from then
            area.highlightRange(
              from, to - from, span.foreground, span.background, span.bold, span.italic
            )
        }
      }

  /** Recompute this editor's diagnostics after its document moves. */
  private def refreshProblems(): Unit =
    config.flatMap(_.analyzer) match
      case Some(analyzer) =>
        diagnosticsSource = Some(analyzer.source)
        val found =
          try analyzer.analyze(text, path)
          catch
            case t if NonFatal(t) =>
              window.app.reportError(s"${analyzer.source} analysis failed: ${describe(t)}")
              Seq.empty
        window.app.replaceProblems(analyzer.source, surfaceId, found)
      case None => clearProblems()

  private def clearProblems(): Unit =
    diagnosticsSource.foreach(source => window.app.clearProblems(source, surfaceId))
    diagnosticsSource = None

  // --- autocomplete -----------------------------------------------------------

  /** Pop the candidate list up at the caret, whatever the trigger. */
  def triggerCompletion(): Unit = showPopup()

  /** Whether the autocomplete popup is showing. */
  def isPopupOpen: Boolean = popupOpen

  private def textChanged(): Unit =
    if !programmatic then
      markDirty(true)
      if popupOpen then updatePopup()
      else maybeTriggerPopup()
      rehighlight()
      refreshProblems()
      window.app.documentChanged(this)

  /** Apply a sibling editor's document state without publishing it again. */
  private[ide] def synchronizeTextFromPeer(value: String, isDirty: Boolean): Unit =
    if text != value || dirty != isDirty then
      programmatic = true
      try
        if text != value then area.text = value
      finally programmatic = false
      dirty = isDirty
      hidePopup()
      rehighlight()
      refreshProblems()
      fireChanged()

  /** Show the popup when the character just typed is a trigger character. */
  private def maybeTriggerPopup(): Unit =
    config.foreach { cfg =>
      cfg.completer.foreach { _ =>
        val text = area.text
        val caret = area.selection.start
        if caret > 0 && caret <= text.length then
          val typed = text.charAt(caret - 1).toString
          if cfg.completionTriggers.contains(typed) then showPopup()
      }
    }

  /** Compute the in-scope candidates, filtered by the word being typed. */
  private def candidates: Seq[String] =
    config
      .flatMap(_.completer)
      .toSeq
      .flatMap { completer =>
        val text = area.text
        val caret = area.selection.start
        val (_, prefix) = wordAt(text, caret)
        completer
          .completions(text, caret)
          .filter(_.toLowerCase.startsWith(prefix.toLowerCase))
      }

  private def showPopup(): Unit =
    val cs = candidates
    if cs.isEmpty then hidePopup()
    else
      popup.setItems(cs)
      popup.selectedIndex = 0
      positionPopup()
      popup.setVisible(true)
      popupOpen = true

  /** Keep the popup in step with the document as the user types. */
  private def updatePopup(): Unit =
    val cs = candidates
    if cs.isEmpty then hidePopup()
    else
      popup.setItems(cs)
      popup.selectedIndex = 0
      positionPopup()

  /**
   * Position the popup from the caret's screen rectangle: just below the
   * caret when there is room, above it when the caret is near the window's
   * bottom edge (the coordinates are bottom-left origin, so "below" is the
   * smaller y). A caret with no layout to report keeps the popup hidden.
   */
  private def positionPopup(): Unit =
    val caret = area.caretRect
    if caret.height == 0 && caret.width == 0 then
      hidePopup()
    else
      val winBounds = window.window.bounds
      val width = math.min(320, math.max(160, popup.items.map(_.length).max * 8 + 24))
      val height = math.min(10, popup.items.size) * 22 + 8
      var x = caret.x - winBounds.x
      var y = caret.y - winBounds.y - height
      if x + width > winBounds.width then x = math.max(0, winBounds.width - width)
      if y < 0 then y = caret.y - winBounds.y + caret.height + 2
      popup.setBounds(Rectangle(x, y, width, height))

  /** Insert the popup's selection over the word being typed, then dismiss. */
  private def acceptPopup(): Unit =
    val candidate = popup.selectedItem.orElse(popup.items.headOption)
    hidePopup()
    candidate.foreach { c =>
      val text = area.text
      val caret = area.selection.start
      val (start, _) = wordAt(text, caret)
      area.setSelection(start, caret)
      area.insert(c)
      // The list box may have taken focus with the click; give it back.
      window.window.focusView(area.nativeHandle)
    }

  private[ide] def hidePopup(): Unit =
    if popupOpen then
      popupOpen = false
      popup.setVisible(false)

  private[ide] def relocateTo(target: IdeWindow): Unit =
    window.window.remove(popup)
    Reparent.moveTo(popup, target.window)
    target.window.add(popup)
    window = target

  /**
   * The word being typed immediately before `caret` — the run of letters,
   * digits, `_` and `-` — as its start offset and the word itself.
   */
  private def wordAt(text: String, caret: Int): (Int, String) =
    var start = math.max(0, caret)
    while start > 0 && isWordChar(text.charAt(start - 1)) do start -= 1
    (start, text.substring(start, math.max(start, caret)))

  private def isWordChar(c: Char): Boolean = c.isLetterOrDigit || c == '_' || c == '-'

  private def describe(t: Throwable): String =
    val msg = t.getMessage
    if msg == null || msg.isEmpty then t.getClass.getSimpleName else msg

object FileEditor:
  private val idCounter = new AtomicLong(0L)
  private[ide] def nextId(): Long = idCounter.incrementAndGet()
