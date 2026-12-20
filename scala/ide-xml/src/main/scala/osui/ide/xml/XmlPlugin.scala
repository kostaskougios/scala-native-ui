package osui.ide.xml

import osui.ide.EditorConfig
import osui.ide.FileEditor
import osui.ide.IdeHost
import osui.ide.IdePlugin
import osui.ide.IdeProblem
import osui.ide.ProblemHandler

/**
 * The XML plugin: the `.xml` extension registered with the editor framework —
 * the [[XmlHighlighter]]'s rules and the [[XmlCompleter]]'s document-derived
 * source, popped up by the `<` trigger — and a "Format" submenu under the
 * Edit menu, whose lines run the pretty-print and re-indent actions against
 * the active editor.
 *
 * Structural XML errors are sent to the shared Problems view as the document
 * changes. A format that cannot be applied is also reported to Output and
 * leaves the document alone: formatting is a request the document can refuse,
 * never a failure that stops the IDE.
 */
final class XmlPlugin extends IdePlugin:

  override def id: String = XmlPlugin.PluginId
  override def name: String = XmlPlugin.PluginName

  override def onLoad(host: IdeHost): Unit =
    host.registerFileEditor(XmlPlugin.Extension, XmlPlugin.config)
    host.registerProblemHandler(XmlPlugin.PluginId, new ProblemHandler:
      override def onProblemActivated(problem: IdeProblem): Unit =
        navigateToProblem(problem, host)
    )
    host.registerEditorAction(
      XmlPlugin.PrettyCommand, "",
      editor => applyFormat(editor, XmlFormatter.pretty, host)
    )
    host.registerEditorAction(
      XmlPlugin.ReindentCommand, "",
      editor => applyFormat(editor, XmlFormatter.reindent, host)
    )
    addFormatMenu(host)

  /** Open the diagnostic's document and place the caret at its source range. */
  private def navigateToProblem(problem: IdeProblem, host: IdeHost): Unit =
    problem.path.foreach: path =>
      host.openFile(path)
      host.activeEditor.filter(_.path.contains(path)).foreach: editor =>
        val offset = problem.offset.getOrElse:
          val lineStart = problem.line.filter(_ > 0).map: line =>
            val starts = editor.text.indices.filter(i => editor.text.charAt(i) == '\n')
            starts.lift(line - 2).map(_ + 1).getOrElse(0)
          .getOrElse(0)
          lineStart + problem.column.filter(_ > 0).map(_ - 1).getOrElse(0)
        val caret = math.max(0, math.min(offset, editor.text.length))
        editor.textArea.setSelection(caret, caret)

  /** The "Format" submenu under Edit, its lines running the format commands. */
  private def addFormatMenu(host: IdeHost): Unit =
    host.menu("Edit").foreach: edit =>
      val format = edit.addSubmenu(XmlPlugin.FormatMenuTitle)
      val pretty = format.addItem(XmlPlugin.PrettyTitle)
      pretty.onAction(_ => host.commands.run(XmlPlugin.PrettyCommand))
      val reindent = format.addItem(XmlPlugin.ReindentTitle)
      reindent.onAction(_ => host.commands.run(XmlPlugin.ReindentCommand))

  /** Reformat the editor's document, or report why it cannot be. */
  private def applyFormat(
      editor: FileEditor,
      format: String => Either[String, String],
      host: IdeHost
  ): Unit =
    format(editor.text) match
      case Right(formatted) =>
        if formatted != editor.text then editor.text = formatted
        else host.reportInfo("the document is already formatted")
      case Left(error) =>
        host.reportError(s"could not format the document: $error")

object XmlPlugin:
  /** The plugin's id, as the service file names it. */
  val PluginId: String = "aide.xml"

  /** The plugin's display name. */
  val PluginName: String = "XML"

  /** The extension the plugin registers, leading dot and all. */
  val Extension: String = ".xml"

  /** The editor configuration the plugin registers for the extension. */
  val config: EditorConfig =
    EditorConfig(
      "XML",
      highlighter = Some(XmlHighlighter),
      completer = Some(XmlCompleter),
      completionTriggers = Set("<"),
      icon = "curlybraces",
      analyzer = Some(XmlAnalyzer)
    )

  /** The command the "Pretty-print" line runs. */
  val PrettyCommand: String = "xml.format"

  /** The command the "Re-indent" line runs. */
  val ReindentCommand: String = "xml.reindent"

  /** The submenu's title, under the Edit menu. */
  val FormatMenuTitle: String = "Format"

  /** The pretty-print line's title. */
  val PrettyTitle: String = "Pretty-print"

  /** The re-indent line's title. */
  val ReindentTitle: String = "Re-indent"
