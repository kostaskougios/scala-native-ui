package osui.ide.xml

import osui.ide.AutocompleteProvider

import scala.collection.mutable

/**
 * The XML autocomplete source: it reads the document being edited and answers
 * what is in scope at the caret — the elements the file uses (the elements
 * open at the caret first, then the rest of the file's vocabulary) while an
 * element name is being typed, and the attribute names seen on the element
 * being written inside its tag.
 *
 * The engine filters the candidates against the word being typed and inserts
 * the accepted one, so a candidate is the bare name — `note`, `id` — and an
 * empty answer (outside a tag, a value being typed, an empty document) simply
 * keeps the popup away.
 */
object XmlCompleter extends AutocompleteProvider:

  override def completions(text: String, caret: Int): Seq[String] =
    val c = math.max(0, math.min(caret, text.length))
    // A `<` immediately before the caret: the tag being written — the scanner
    // has nothing to say about it yet (a lone `<` at the end of a document is
    // text to it), but the caret is exactly where a name is about to go.
    if c > 0 && text.charAt(c - 1) == '<' then nameContext(text, c)
    else
      val tokens = XmlScanner.scan(text)
      tokens.collectFirst { case t: XmlTag if t.start < c && (c < t.end || t.unterminated) => t } match
        case Some(tag) =>
          if c <= tag.nameEnd then nameContext(text, c) // still typing the name
          else if hasEqualsBefore(text, tag, c) then Seq.empty // a value is being typed
          else attributesOf(text, tokens, tag.name)
        case None => Seq.empty

  /**
   * The candidates while an element name is being typed: the elements open at
   * the caret — innermost first — then the rest of the file's vocabulary, in
   * order of first appearance.
   */
  private def nameContext(text: String, caret: Int): Seq[String] =
    val tokens = XmlScanner.scan(text)
    val open = mutable.ArrayBuffer.empty[String]
    tokens.foreach:
      case tag: XmlTag if tag.end <= caret && !tag.unterminated =>
        // A flat chain on purpose: a nested `if … then if … then` with the
        // `else` on the next line binds the else to the inner if, not this
        // one — the open stack would silently miss every opening tag.
        val closes = tag.closing && open.nonEmpty
        val opens = !tag.closing && !tag.selfClosing
        if closes then open.remove(open.length - 1)
        else if opens then open += tag.name
      case _ => ()
    // The file's vocabulary: the names of the complete tags, in order of
    // first appearance — the partial tag being written is not part of it.
    val vocabulary = tokens.collect { case t: XmlTag if !t.unterminated => t.name }.distinct
    val openSet = open.toSet
    (open.reverse.toSeq ++ vocabulary.filterNot(openSet)).distinct

  /**
   * The attribute names seen on elements named `name` anywhere in the
   * document, in order of first appearance, de-duplicated.
   */
  private def attributesOf(text: String, tokens: Seq[XmlToken], name: String): Seq[String] =
    val seen = mutable.Set.empty[String]
    val out = mutable.ArrayBuffer.empty[String]
    tokens.foreach:
      case tag: XmlTag if tag.name == name =>
        tag.attributes.foreach: a =>
          val attr = text.substring(a.nameStart, a.nameEnd)
          if seen.add(attr) then out += attr
      case _ => ()
    out.toSeq

  /**
   * Whether an `=` outside a quoted value lies between the tag's name and the
   * caret — the point where a value, not an attribute name, is being typed.
   */
  private def hasEqualsBefore(text: String, tag: XmlTag, caret: Int): Boolean =
    val stop = math.min(caret, tag.end)
    var i = tag.nameEnd
    var quote = '\u0000'
    var found = false
    while i < stop && !found do
      val c = text.charAt(i)
      // A flat chain on purpose, as in nameContext: the dangling else of a
      // nested if binds to the inner if, which would swallow the `=` check.
      val inside = quote != '\u0000'
      if inside && c == quote then quote = '\u0000'
      else if !inside && (c == '"' || c == '\'') then quote = c
      else if !inside && c == '=' then found = true
      i += 1
    found