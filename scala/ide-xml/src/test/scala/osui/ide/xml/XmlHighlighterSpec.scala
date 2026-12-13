package osui.ide.xml

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rgb
import osui.common.TextRange
import osui.ide.HighlightSpan

/**
 * The XML highlighting rules against plain documents: the tags, the attribute
 * names, the attribute values, the comments and the text content — including
 * the quote-aware corners (a `>` inside a value, an unterminated tag) and the
 * order the engine applies the spans in.
 */
class XmlHighlighterSpec extends AnyFlatSpec with Matchers:

  private val Tag = Rgb(0.13, 0.38, 0.67)
  private val AttrName = Rgb(0.6, 0.2, 0.2)
  private val AttrValue = Rgb(0.2, 0.5, 0.35)
  private val Comment = Rgb(0.55, 0.55, 0.55)
  private val Text = Rgb(0.35, 0.35, 0.35)

  "XmlHighlighter" should "color the tags" in:
    val text = "<note>text</note>"
    val spans = XmlHighlighter.highlight(text)
    spans should contain (HighlightSpan(TextRange(0, 6), Tag))
    spans should contain (HighlightSpan(TextRange(10, 17), Tag))

  it should "color the text content between the tags" in:
    val spans = XmlHighlighter.highlight("<note>text</note>")
    spans should contain (HighlightSpan(TextRange(6, 10), Text))

  it should "color attribute names and values" in:
    val spans = XmlHighlighter.highlight("""<note id="1">""")
    spans should contain (HighlightSpan(TextRange(0, 13), Tag))
    spans should contain (HighlightSpan(TextRange(6, 8), AttrName))
    spans should contain (HighlightSpan(TextRange(10, 11), AttrValue))

  it should "color single-quoted values too" in:
    val spans = XmlHighlighter.highlight("<a t='v'>")
    spans should contain (HighlightSpan(TextRange(3, 4), AttrName))
    spans should contain (HighlightSpan(TextRange(6, 7), AttrValue))

  it should "color comments in grey italics" in:
    val spans = XmlHighlighter.highlight("<!-- hi -->")
    spans shouldBe Seq(HighlightSpan(TextRange(0, 11), Comment, italic = true))

  it should "color declarations like tags" in:
    val pi = XmlHighlighter.highlight("""<?xml version="1.0"?>""")
    pi shouldBe Seq(HighlightSpan(TextRange(0, 21), Tag))
    val doctype = XmlHighlighter.highlight("<!DOCTYPE note>")
    doctype shouldBe Seq(HighlightSpan(TextRange(0, 15), Tag))

  it should "keep a '>' inside a value inside the tag" in:
    // The `>` at index 6 is inside the quoted value: the tag runs to index 8.
    val spans = XmlHighlighter.highlight("""<a t=">">""")
    spans should contain (HighlightSpan(TextRange(0, 9), Tag))
    spans.count(_.range == TextRange(0, 9)) shouldBe 1

  it should "run an unterminated tag to the end" in:
    val spans = XmlHighlighter.highlight("<note")
    spans shouldBe Seq(HighlightSpan(TextRange(0, 5), Tag))

  it should "read an empty document as no spans" in:
    XmlHighlighter.highlight("") shouldBe empty

  it should "answer the tag span before the attribute spans, so they win" in:
    val spans = XmlHighlighter.highlight("""<a id="1">""")
    // The engine applies the spans in order: the tag frame first, the attribute
    // name over it, the value over those.
    spans.head shouldBe HighlightSpan(TextRange(0, 10), Tag)
    spans(1) shouldBe HighlightSpan(TextRange(3, 5), AttrName)
    spans(2) shouldBe HighlightSpan(TextRange(7, 8), AttrValue)