package osui.ide.settings

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/**
 * SnakeYAML-backed settings adapter against plain documents: the flat and nested
 * forms, comments, quoting and escapes, and the failures the stores fall back
 * on. The writer's round trip — a dumped document reads back to the same map —
 * is pinned down here too.
 */
class YamlSpec extends AnyFlatSpec with Matchers:

  "Yaml.parse" should "read a flat document" in:
    val doc = """|# a comment
                 |editor.fontSize: 14
                 |theme: dark
                 |""".stripMargin
    Yaml.parse(doc) shouldBe Map(
      "editor.fontSize" -> "14",
      "theme" -> "dark"
    )

  it should "flatten a nested document onto dotted keys" in:
    val doc = """|editor:
                 |  fontSize: 14
                 |  fontName: Mono
                 |ui:
                 |  theme: dark
                 |""".stripMargin
    Yaml.parse(doc) shouldBe Map(
      "editor.fontSize" -> "14",
      "editor.fontName" -> "Mono",
      "ui.theme" -> "dark"
    )

  it should "read deeply nested documents" in:
    val doc = """|a:
                 |  b:
                 |    c: value
                 |""".stripMargin
    Yaml.parse(doc) shouldBe Map("a.b.c" -> "value")

  it should "skip blank lines and comment-only lines" in:
    val doc = """|
                 |# one
                 |
                 |   # indented comment
                 |key: value
                 |# two
                 |""".stripMargin
    Yaml.parse(doc) shouldBe Map("key" -> "value")

  it should "read an empty document as the empty map" in:
    Yaml.parse("") shouldBe Map.empty
    Yaml.parse("# only a comment\n") shouldBe Map.empty

  it should "read an empty value as the empty string" in:
    Yaml.parse("key:\n") shouldBe Map("key" -> "")
    Yaml.parse("key: # just a comment\n") shouldBe Map("key" -> "")

  it should "read quoted values, unescaped" in:
    val doc =
      """|a: "hello world"
         |b: 'single quoted'
         |c: "say \"hi\""
         |""".stripMargin
    Yaml.parse(doc) shouldBe Map(
      "a" -> "hello world",
      "b" -> "single quoted",
      "c" -> "say \"hi\""
    )

  it should "read single quotes doubled as an escape" in:
    Yaml.parse("a: 'it''s here'\n") shouldBe Map("a" -> "it's here")

  it should "cut a trailing comment off an unquoted value" in:
    Yaml.parse("key: value # the comment\n") shouldBe Map("key" -> "value")

  it should "keep a hash that is not preceded by a space" in:
    Yaml.parse("url: http://example.com/a#b\n") shouldBe Map(
      "url" -> "http://example.com/a#b"
    )

  it should "let a later duplicate key win" in:
    Yaml.parse("a: one\na: two\n") shouldBe Map("a" -> "two")

  it should "read quoted keys" in:
    Yaml.parse("\"odd key\": value\n") shouldBe Map("odd key" -> "value")

  it should "reject a line without a colon" in:
    val t = intercept[Yaml.YamlParseException](Yaml.parse("not a mapping line\n"))
    t.getMessage should include("key: value")

  it should "reject an unterminated quoted value" in:
    intercept[Yaml.YamlParseException](Yaml.parse("a: \"oops\n"))

  it should "reject content trailing a quoted value" in:
    intercept[Yaml.YamlParseException](Yaml.parse("a: \"ok\" trailing\n"))

  it should "reject a tab in the indentation" in:
    intercept[Yaml.YamlParseException](Yaml.parse("a:\n\tb: value\n"))

  it should "reject an empty key" in:
    intercept[Yaml.YamlParseException](Yaml.parse(": value\n"))

  "Yaml.dump" should "write a nested document under a header comment" in:
    val text = Yaml.dump(Map("editor.fontSize" -> "14", "theme" -> "dark"))
    text should startWith("# AIDE settings")
    text should include("editor:\n  fontSize: 14\n")
    text should include("theme: dark\n")

  it should "round trip through parse" in:
    val values = Map(
      "editor.fontSize" -> "14",
      "editor.fontName" -> "Mono",
      "theme" -> "dark",
      "odd key" -> "with spaces",
      "colon" -> "a: b",
      "hash" -> "a # b",
      "empty" -> "",
      "quoted" -> "say \"hi\""
    )
    Yaml.parse(Yaml.dump(values)) shouldBe values

  it should "dump the empty map as just the header" in:
    val text = Yaml.dump(Map.empty)
    text should startWith("# AIDE settings")
    Yaml.parse(text) shouldBe Map.empty
