package osui.ide.xml

import scala.collection.mutable

/**
 * The XML formatter: a mini-DOM over [[XmlScanner]]'s token stream, answering
 * a reformatted document or the reason the document cannot be reformatted.
 *
 *   - [[pretty]] lays the document out one node per line, indented two spaces
 *     per nesting level — an element whose content is text (or nothing) stays
 *     on one line, comments and declarations keep their text as they are;
 *   - [[reindent]] keeps the document's own lines and fixes only their leading
 *     indentation, from the tag structure at each line's start.
 *
 * Both reject a document that is not well-formed — a mismatched or unclosed
 * tag, an unterminated construct — with the reason, and leave the document
 * alone: formatting is a request the document can refuse.
 */
object XmlFormatter:

  /** The indentation one nesting level adds. */
  val Indent: String = "  "

  /** Pretty-print `text`: one node per line, indented by nesting depth. */
  def pretty(text: String): Either[String, String] =
    val tokens = XmlScanner.scan(text)
    parse(text, tokens).flatMap(nodes => Right(layout(nodes, 0)))

  /** Re-indent `text`: keep its lines, fix their leading indentation. */
  def reindent(text: String): Either[String, String] =
    val tokens = XmlScanner.scan(text)
    parse(text, tokens).flatMap(_ => Right(reindentLines(text, tokens)))

  // --- the mini-DOM -------------------------------------------------------------

  /**
   * Parse the token stream into a node tree, rejecting a document that is not
   * well-formed: an unterminated construct, a closing tag without an opening
   * one, a closing tag that does not match, an element left open at the end.
   */
  private def parse(text: String, tokens: Seq[XmlToken]): Either[String, Seq[Node]] =
    val roots = mutable.ArrayBuffer.empty[Node]
    // The elements open at the cursor of the parse: (name, open tag's text,
    // children so far).
    val open = mutable.ArrayBuffer.empty[(String, String, mutable.ArrayBuffer[Node])]
    var error: Option[String] = None
    var i = 0

    def add(node: Node): Unit =
      if open.nonEmpty then open.last._3 += node else roots += node

    while i < tokens.length && error.isEmpty do
      tokens(i) match
        case t: XmlTag if t.unterminated => error = Some("unterminated tag")
        case t: XmlComment if t.unterminated => error = Some("unterminated comment")
        case t: XmlDeclaration if t.unterminated => error = Some("unterminated declaration")
        case t: XmlTag if t.closing =>
          val raw = text.substring(t.start, t.end)
          if open.isEmpty then
            error = Some(s"closing tag </${t.name}> without an opening tag")
          else if open.last._1 != t.name then
            error = Some(s"closing tag </${t.name}> does not match <${open.last._1}>")
          else
            val (_, openRaw, children) = open.remove(open.length - 1)
            add(Element(openRaw, Some(raw), children.toSeq))
        case t: XmlTag if t.selfClosing =>
          add(Element(text.substring(t.start, t.end), None, Nil))
        case t: XmlTag =>
          open += ((t.name, text.substring(t.start, t.end), mutable.ArrayBuffer.empty[Node]))
        case t: XmlComment => add(CommentNode(text.substring(t.start, t.end)))
        case t: XmlDeclaration => add(DeclarationNode(text.substring(t.start, t.end)))
        case t: XmlText => add(TextNode(text.substring(t.start, t.end)))
      i += 1

    if error.isEmpty && open.nonEmpty then error = Some(s"unclosed tag <${open.last._1}>")
    error match
      case Some(message) => Left(message)
      case None => Right(roots.toSeq)

  /** A node of the mini-DOM. */
  private sealed trait Node

  /** An element: its open tag's text, its close tag's when it has one, its children. */
  private final case class Element(
      openRaw: String,
      closeRaw: Option[String],
      children: Seq[Node]
  ) extends Node

  private final case class CommentNode(raw: String) extends Node
  private final case class DeclarationNode(raw: String) extends Node
  private final case class TextNode(raw: String) extends Node

  // --- pretty-print ----------------------------------------------------------------

  /** Lay `nodes` out at `depth`, one node per line. */
  private def layout(nodes: Seq[Node], depth: Int): String =
    val sb = new StringBuilder
    nodes.foreach:
      case CommentNode(raw) => sb.append(raw).append('\n')
      case DeclarationNode(raw) => sb.append(raw).append('\n')
      case TextNode(raw) =>
        val trimmed = raw.trim
        if trimmed.nonEmpty then appendIndent(sb, depth).append(trimmed).append('\n')
      case el: Element =>
        el.closeRaw match
          case None => // self-closing: as it was written
            appendIndent(sb, depth).append(el.openRaw).append('\n')
          case Some(close) =>
            val hasElementChildren = el.children.exists:
              case _: Element => true
              case _ => false
            if !hasElementChildren then
              // Text-only (or empty) content: the element stays on one line.
              val inner = el.children.collect { case TextNode(raw) => raw.trim }
                .filter(_.nonEmpty)
                .mkString
              appendIndent(sb, depth).append(el.openRaw).append(inner).append(close).append('\n')
            else
              appendIndent(sb, depth).append(el.openRaw).append('\n')
              sb.append(layout(el.children, depth + 1))
              appendIndent(sb, depth).append(close).append('\n')
    sb.toString

  /** Two spaces per nesting level, appended to `sb`; `sb` back for chaining. */
  private def appendIndent(sb: StringBuilder, depth: Int): StringBuilder =
    var i = 0
    while i < depth do
      sb.append(Indent)
      i += 1
    sb

  // --- re-indent --------------------------------------------------------------------

  /**
   * Rebuild `text` line by line: every line keeps its text, its leading
   * indentation replaced by the tag structure's at the line's start — except
   * the lines inside a multi-line comment or declaration, which stay exactly
   * as they were written.
   */
  private def reindentLines(text: String, tokens: Seq[XmlToken]): String =
    val lines = text.split("\n", -1)
    val sb = new StringBuilder
    var offset = 0 // the current line's start offset in `text`
    var idx = 0
    while idx < lines.length do
      val line = lines(idx)
      val insideComment = tokens.exists:
        case t: XmlComment => t.start < offset && offset < t.end
        case t: XmlDeclaration => t.start < offset && offset < t.end
        case _ => false
      if insideComment then sb.append(line)
      else if line.trim.nonEmpty then
        sb.append(Indent * depthAt(tokens, offset)).append(line.trim)
      if idx < lines.length - 1 then sb.append('\n')
      offset += line.length + 1
      idx += 1
    sb.toString

  /**
   * The nesting depth at `lineStart`: the elements opened before the line and
   * not yet closed — a line that opens with a closing tag indents at the
   * element it closes, not at its parent's child level.
   */
  private def depthAt(tokens: Seq[XmlToken], lineStart: Int): Int =
    var depth = 0
    tokens.foreach:
      case t: XmlTag if t.end <= lineStart =>
        if t.closing then depth = math.max(0, depth - 1)
        else if !t.selfClosing then depth += 1
      case _ => ()
    tokens.find(t => t.start >= lineStart) match
      case Some(t: XmlTag) if t.closing => math.max(0, depth - 1)
      case _ => depth