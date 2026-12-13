package osui.ide.csv

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rgb
import osui.common.TextRange
import osui.ide.HighlightSpan

/**
 * The CSV highlighting rules against plain documents: the header row, the
 * delimiters, the quoted fields — including the quote-aware corners (a comma
 * inside quotes, a doubled quote, an unterminated field) — and the order the
 * engine applies the spans in.
 */
class CsvHighlighterSpec extends AnyFlatSpec with Matchers:

  private val Header = Rgb(0.13, 0.38, 0.67)
  private val Delimiter = Rgb(0.55, 0.55, 0.55)
  private val Quoted = Rgb(0.2, 0.5, 0.35)

  private def spansAt(spans: Seq[HighlightSpan], from: Int): Seq[HighlightSpan] =
    spans.filter(_.range.start == from)

  "CsvHighlighter" should "highlight the header row in bold blue" in:
    val text = "name,age\nalice,30\n"
    val spans = CsvHighlighter.highlight(text)
    val header = spans.find(_.range == TextRange(0, 8)).get
    header.foreground shouldBe Header
    header.bold shouldBe true
    // The data rows keep their delimiters tinted, and nothing else.
    spans.filter(_.range.start >= 9) shouldBe
      Seq(HighlightSpan(TextRange(14, 15), Delimiter))

  it should "tint the delimiters between fields" in:
    val text = "a,b,c"
    val spans = CsvHighlighter.highlight(text)
    spans.filter(_.foreground == Delimiter).map(_.range) shouldBe
      Seq(TextRange(1, 2), TextRange(3, 4))

  it should "leave a comma inside a quoted field alone" in:
    val text = """"a,b",c"""
    // "a,b" is one quoted field; only the comma after it is a delimiter.
    val spans = CsvHighlighter.highlight(text)
    spans.filter(_.foreground == Delimiter).map(_.range) shouldBe Seq(TextRange(5, 6))

  it should "tint quoted fields, escapes and all" in:
    val text = """"say ""hi"" ok",x"""
    val spans = CsvHighlighter.highlight(text)
    val quoted = spans.find(_.foreground == Quoted).get
    quoted.range shouldBe TextRange(0, 15) // the whole "say ""hi"" ok" run

  it should "run an unterminated quoted field to the end" in:
    val text = "a,\"oops"
    val spans = CsvHighlighter.highlight(text)
    val quoted = spans.find(_.foreground == Quoted).get
    quoted.range shouldBe TextRange(2, 7)

  it should "read an empty document as no spans" in:
    CsvHighlighter.highlight("") shouldBe empty

  it should "treat a one-line document as its own header" in:
    val spans = CsvHighlighter.highlight("a,b")
    spans should contain (HighlightSpan(TextRange(0, 3), Header, bold = true))

  it should "answer the field spans before the header, so the header wins" in:
    val text = "a,b\n"
    val spans = CsvHighlighter.highlight(text)
    // The delimiter inside the header row is overruled by the header span:
    // the header comes last in the engine's application order.
    spans.last.range shouldBe TextRange(0, 3)
    spans.last.bold shouldBe true