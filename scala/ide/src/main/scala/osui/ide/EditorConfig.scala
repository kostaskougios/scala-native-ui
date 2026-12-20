package osui.ide

import osui.common.Rgb
import osui.common.TextRange
import java.nio.file.Path

/**
 * One highlighted span of a document: the character range, the foreground
 * colour (always applied), the optional background (applied only when present
 * with a positive alpha) and the bold / italic font traits derived from the
 * area's font. The unit a [[SyntaxHighlighter]] reports in.
 */
final case class HighlightSpan(
    range: TextRange,
    foreground: Rgb,
    background: Option[Rgb] = None,
    bold: Boolean = false,
    italic: Boolean = false
)

/**
 * The syntax-highlighting rules of a file type: given the document's text,
 * report the spans to highlight. The engine re-applies them on every text
 * change — a span is a presentation request, re-derived from the current text
 * each time, so highlighting survives edits by construction.
 *
 * Ranges are half-open and counted in characters, the same unit the text area
 * cuts and pastes in; out-of-range values are clamped by the area.
 */
trait SyntaxHighlighter:
  /** The spans to highlight in `text`, in any order. */
  def highlight(text: String): Seq[HighlightSpan]

/**
 * The autocomplete source of a file type: given the document's text and the
 * caret's character offset, report the completion candidates in scope. The
 * engine filters them against the word being typed, shows them near the caret
 * and inserts the accepted candidate; a provider only has to know what is in
 * scope (the XML plugin, for instance, parses the document to offer its open
 * elements and their attributes).
 */
trait AutocompleteProvider:
  /** The candidates in scope at `caret` in `text`, best first. */
  def completions(text: String, caret: Int): Seq[String]

/** Diagnostics derived from the current contents of one open document. */
trait DocumentAnalyzer:
  /** The source id used to replace and clear this analyzer's previous results. */
  def source: String

  /** Analyze text, returning problems with positions relative to `text`. */
  def analyze(text: String, path: Option[Path]): Seq[IdeProblem]

/**
 * The editor configuration of a file type: what to call it, how to highlight
 * it and what to autocomplete. Plugins register one per file extension with
 * the host; the editor framework looks it up by the open file's extension.
 *
 * @param fileTypeName human-readable name, reported about the editor
 * @param highlighter the syntax-highlighting rules, when the type has any
 * @param completer the autocomplete source, when the type has any
 * @param completionTriggers the single characters that pop the candidate list
 *   up when typed (besides the explicit completion key binding)
 * @param icon a system symbol name (e.g. "curlybraces") for files of this
 *   type — the file tree renders it next to the label; empty means no icon
 * @param analyzer diagnostics to refresh when the document changes
 */
final case class EditorConfig(
    fileTypeName: String,
    highlighter: Option[SyntaxHighlighter] = None,
    completer: Option[AutocompleteProvider] = None,
    completionTriggers: Set[String] = Set("."),
    icon: String = "",
    analyzer: Option[DocumentAnalyzer] = None
)
