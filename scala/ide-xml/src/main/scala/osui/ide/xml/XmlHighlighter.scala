package osui.ide.xml

import osui.common.Rgb
import osui.common.TextRange
import osui.ide.HighlightSpan
import osui.ide.SyntaxHighlighter

import scala.collection.mutable

/**
 * The XML highlighting rules, over [[XmlScanner]]'s token stream: tags in
 * blue, attribute names in maroon, attribute values in a muted green,
 * comments in grey italics and text content in a muted grey — the five things
 * that make a markup file legible at a glance.
 *
 * The spans are answered in the order the engine applies them: a tag's span
 * first, its attribute names over it, its values over those — so a value
 * inside a tag reads as a value, and an attribute name as a name, and the tag
 * itself as the frame beneath.
 */
object XmlHighlighter extends SyntaxHighlighter:

  /** Tags and declarations: blue. */
  private val TagColor = Rgb(0.13, 0.38, 0.67)

  /** Attribute names: maroon. */
  private val AttrNameColor = Rgb(0.6, 0.2, 0.2)

  /** Attribute values: a muted green. */
  private val AttrValueColor = Rgb(0.2, 0.5, 0.35)

  /** Comments: grey italics. */
  private val CommentColor = Rgb(0.55, 0.55, 0.55)

  /** Text content: a muted grey. */
  private val TextColor = Rgb(0.35, 0.35, 0.35)

  override def highlight(text: String): Seq[HighlightSpan] =
    val spans = mutable.ArrayBuffer.empty[HighlightSpan]
    XmlScanner.scan(text).foreach:
      case XmlTag(start, end, _, _, _, _, _, attributes, _) =>
        spans += HighlightSpan(TextRange(start, end), TagColor)
        attributes.foreach(a =>
          spans += HighlightSpan(TextRange(a.nameStart, a.nameEnd), AttrNameColor)
        )
        attributes.foreach(a =>
          if a.valueStart >= 0 then
            spans += HighlightSpan(TextRange(a.valueStart, a.valueEnd), AttrValueColor)
        )
      case XmlComment(start, end, _) =>
        spans += HighlightSpan(TextRange(start, end), CommentColor, italic = true)
      case XmlDeclaration(start, end, _) =>
        spans += HighlightSpan(TextRange(start, end), TagColor)
      case XmlText(start, end) =>
        spans += HighlightSpan(TextRange(start, end), TextColor)
    spans.toSeq