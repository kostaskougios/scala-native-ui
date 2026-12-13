package osui.ide.xml

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/**
 * The XML formatter against plain documents: pretty-print lays one node per
 * line (text-only elements staying on one line), re-indent keeps the document's
 * own lines and fixes their indentation, and both refuse a document that is
 * not well-formed — with the reason, leaving the document alone.
 */
class XmlFormatterSpec extends AnyFlatSpec with Matchers:

  "XmlFormatter.pretty" should "lay one element per line, indented by depth" in:
    XmlFormatter.pretty("<root><note>x</note></root>") shouldBe
      Right("<root>\n  <note>x</note>\n</root>\n")

  it should "keep a text-only element on one line" in:
    XmlFormatter.pretty("<root><a>x</a><b>y</b></root>") shouldBe
      Right("<root>\n  <a>x</a>\n  <b>y</b>\n</root>\n")

  it should "keep empty elements on one line" in:
    XmlFormatter.pretty("<a></a>") shouldBe Right("<a></a>\n")
    XmlFormatter.pretty("""<a x="1"></a>""") shouldBe Right("""<a x="1"></a>""" + "\n")

  it should "keep self-closing tags as they were written" in:
    XmlFormatter.pretty("<root><br/><hr /></root>") shouldBe
      Right("<root>\n  <br/>\n  <hr />\n</root>\n")

  it should "lay text runs of a mixed element on their own lines" in:
    XmlFormatter.pretty("<a>x<b/>y</a>") shouldBe
      Right("<a>\n  x\n  <b/>\n  y\n</a>\n")

  it should "keep comments and declarations as they were written" in:
    XmlFormatter.pretty("""<?xml version="1.0"?>""") shouldBe
      Right("""<?xml version="1.0"?>""" + "\n")
    XmlFormatter.pretty("<!-- hi --><a/>") shouldBe
      Right("<!-- hi -->\n<a/>\n")

  it should "be stable on an already-pretty document" in:
    val once = XmlFormatter.pretty("<root><a><b>x</b></a></root>").toOption.get
    XmlFormatter.pretty(once) shouldBe Right(once)

  it should "reject a mismatched closing tag" in:
    val result = XmlFormatter.pretty("<a><b></a></b>")
    result.isLeft shouldBe true
    result.left.toOption.get should include ("does not match")

  it should "reject a closing tag without an opening one" in:
    XmlFormatter.pretty("</a>").isLeft shouldBe true

  it should "reject an element left open" in:
    val result = XmlFormatter.pretty("<a><b/>")
    result.isLeft shouldBe true
    result.left.toOption.get should include ("unclosed")

  it should "reject an unterminated comment" in:
    XmlFormatter.pretty("<!-- x").isLeft shouldBe true

  "XmlFormatter.reindent" should "fix the indentation and keep the lines" in:
    XmlFormatter.reindent("<root>\n    <note>x</note>\n</root>\n") shouldBe
      Right("<root>\n  <note>x</note>\n</root>\n")

  it should "indent a closing tag at the element it closes" in:
    XmlFormatter.reindent("<root>\n<a>\n<b/>\n</a>\n</root>") shouldBe
      Right("<root>\n  <a>\n    <b/>\n  </a>\n</root>")

  it should "keep the lines inside a multi-line comment as they were" in:
    val text = "<!--\n   keep me\n--><a/>"
    XmlFormatter.reindent(text) shouldBe Right(text)

  it should "reject a document that is not well-formed" in:
    XmlFormatter.reindent("<a><b></a></b>").isLeft shouldBe true
    XmlFormatter.reindent("<a").isLeft shouldBe true