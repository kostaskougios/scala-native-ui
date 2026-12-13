package osui.ide.csv

import osui.common.Rgb
import osui.common.TextRange
import osui.ide.HighlightSpan
import osui.ide.SyntaxHighlighter

import scala.collection.mutable

/**
 * The CSV highlighting rules: the header row in bold blue, the delimiters
 * between fields in grey, and quoted fields in a muted green — the three
 * things that make a comma-separated file legible at a glance.
 *
 * The scan is quote-aware: a comma inside a quoted field is part of the
 * field, not a delimiter, and a doubled quote (`""`) inside a quoted field is
 * an escape, not a close. The spans are answered in the order the engine
 * applies them — field spans first, the header last — so a delimiter inside
 * the header row is overruled by the header and the row reads as one piece.
 */
object CsvHighlighter extends SyntaxHighlighter:

  /** The header row: bold blue. */
  private val HeaderColor = Rgb(0.13, 0.38, 0.67)

  /** The delimiters between fields: grey. */
  private val DelimiterColor = Rgb(0.55, 0.55, 0.55)

  /** Quoted fields: a muted green. */
  private val QuotedColor = Rgb(0.2, 0.5, 0.35)

  override def highlight(text: String): Seq[HighlightSpan] =
    val spans = mutable.ArrayBuffer.empty[HighlightSpan]

    // --- the fields: delimiters and quoted runs, quote-aware -------------------
    var inQuotes = false
    var quoteStart = -1
    var i = 0
    while i < text.length do
      val c = text.charAt(i)
      if c == '"' then
        if !inQuotes then
          inQuotes = true
          quoteStart = i
        else if i + 1 < text.length && text.charAt(i + 1) == '"' then
          // A doubled quote inside the field is an escape: skip the pair.
          i += 1
        else
          inQuotes = false
          spans += HighlightSpan(TextRange(quoteStart, i + 1), QuotedColor)
      else if c == ',' && !inQuotes then
        spans += HighlightSpan(TextRange(i, i + 1), DelimiterColor)
      i += 1

    // An unterminated quoted field runs to the end of the document.
    if inQuotes && quoteStart >= 0 then
      spans += HighlightSpan(TextRange(quoteStart, text.length), QuotedColor)

    // --- the header row, last so it overrules the field spans beneath it -------
    val lineBreak = text.indexOf('\n')
    val headerEnd = if lineBreak < 0 then text.length else lineBreak
    if headerEnd > 0 then
      spans += HighlightSpan(TextRange(0, headerEnd), HeaderColor, bold = true)

    spans.toSeq