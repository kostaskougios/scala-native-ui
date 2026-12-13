package osui.ide.xml

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/**
 * The XML autocomplete source against plain documents: the file's element
 * vocabulary at a fresh `<`, the open elements first, the attributes of the
 * element being written, and the silences — outside a tag, a value being
 * typed, an empty document.
 */
class XmlCompleterSpec extends AnyFlatSpec with Matchers:

  "XmlCompleter" should "offer the file's element names at a fresh '<'" in:
    val text = "<note><to>a</to><from>b</from></note><"
    XmlCompleter.completions(text, text.length) shouldBe Seq("note", "to", "from")

  it should "offer the open elements first, innermost first" in:
    // Inside <root><item>, at a fresh `<`: item is the innermost open element.
    val text = "<root><item><"
    XmlCompleter.completions(text, text.length) shouldBe Seq("item", "root")

  it should "offer the attributes of the tag being written" in:
    val text = """<note id="1">x</note><note """
    XmlCompleter.completions(text, text.length) shouldBe Seq("id")

  it should "offer the attributes of the tag being edited" in:
    // The caret sits inside an existing, terminated tag: its attributes are
    // what is in scope.
    val text = """<note id="1" lang="en">"""
    XmlCompleter.completions(text, 6) shouldBe Seq("id", "lang")

  it should "offer the whole vocabulary for a partial name — the engine filters" in:
    val text = "<root><note>x</note><no"
    XmlCompleter.completions(text, text.length) shouldBe Seq("root", "note")

  it should "offer nothing while a value is being typed" in:
    val text = "<note id="
    XmlCompleter.completions(text, text.length) shouldBe empty

  it should "offer nothing outside a tag" in:
    val text = "<note>hello</note>"
    XmlCompleter.completions(text, 8) shouldBe empty

  it should "read an empty document as no candidates" in:
    XmlCompleter.completions("", 0) shouldBe empty