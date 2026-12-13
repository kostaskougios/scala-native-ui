package osui.ide.xml

import scala.collection.mutable

/**
 * The XML token stream — what the highlighter, the completer and the formatter
 * are built on: one scan of a document, answered as positioned tokens.
 *
 * [[XmlScanner.scan]] is deliberately forgiving — an editor sees half-written
 * documents, and a token that runs to the end of the document (`unterminated`)
 * is a report, not a failure:
 *
 *   - a comment (`<!--` … `-->`), a processing instruction (`<?` … `?>`) or a
 *     declaration (`<!` … `>`) is one token each;
 *   - a tag is one token carrying its name's range, its attributes' ranges
 *     (name and quoted value, or none) and whether it closes or self-closes —
 *     a `>` inside a quoted value does not end it;
 *   - everything else is text: a `<` that does not start markup (`a < b`) is
 *     part of the text run around it.
 *
 * Ranges are half-open and counted in characters, the same unit the rest of
 * the editor works in.
 */
object XmlScanner:

  /** Scan `text` into its token stream, in document order. */
  def scan(text: String): Seq[XmlToken] =
    val tokens = mutable.ArrayBuffer.empty[XmlToken]
    val n = text.length
    var i = 0
    while i < n do
      if text.charAt(i) == '<' && startsMarkup(text, i) then
        if text.startsWith("<!--", i) then
          val close = text.indexOf("-->", i + 4)
          if close < 0 then
            tokens += XmlComment(i, n, unterminated = true)
            i = n
          else
            tokens += XmlComment(i, close + 3, unterminated = false)
            i = close + 3
        else if text.startsWith("<?", i) then
          val close = text.indexOf("?>", i + 2)
          if close < 0 then
            tokens += XmlDeclaration(i, n, unterminated = true)
            i = n
          else
            tokens += XmlDeclaration(i, close + 2, unterminated = false)
            i = close + 2
        else if text.startsWith("<!", i) then
          val close = text.indexOf('>', i + 2)
          if close < 0 then
            tokens += XmlDeclaration(i, n, unterminated = true)
            i = n
          else
            tokens += XmlDeclaration(i, close + 1, unterminated = false)
            i = close + 1
        else
          val tag = scanTag(text, i)
          tokens += tag
          i = tag.end
      else
        // A text run up to the next markup-starting `<`.
        var j = i
        while j < n && !(text.charAt(j) == '<' && startsMarkup(text, j)) do j += 1
        tokens += XmlText(i, j)
        i = j
    tokens.toSeq

  /**
   * Whether a `<` at `i` starts markup: a letter, `</` followed by a letter,
   * `<?` or `<!` after it. A `<` that starts none of these (comparison, a
   * stray angle bracket) is text.
   */
  private def startsMarkup(text: String, i: Int): Boolean =
    val n = text.length
    i + 1 < n && {
      val c = text.charAt(i + 1)
      c.isLetter || c == '?' || c == '!' ||
      (c == '/' && i + 2 < n && text.charAt(i + 2).isLetter)
    }

  /**
   * Scan the tag starting at `i` — `<name …>` or `</name>` — reading its
   * attributes up to the `>`: names and their quoted (or unquoted) values,
   * the self-closing marker. An attribute value's quotes bound the value, so
   * a `>` inside one does not end the tag; a tag with no `>` before the end
   * of the document runs to it, `unterminated`.
   */
  private def scanTag(text: String, start: Int): XmlTag =
    val n = text.length
    var i = start + 1
    val closing = text.charAt(i) == '/'
    if closing then i += 1

    val nameStart = i
    while i < n && isNameChar(text.charAt(i)) do i += 1
    val nameEnd = i
    val name = text.substring(nameStart, nameEnd)

    val attributes = mutable.ArrayBuffer.empty[XmlAttribute]
    var selfClosing = false
    var end = n
    var terminated = false
    while i < n && !terminated do
      val c = text.charAt(i)
      if c == '>' then
        end = i + 1
        terminated = true
      else if c == '/' && i + 1 < n && text.charAt(i + 1) == '>' then
        selfClosing = true
        end = i + 2
        terminated = true
      else if c == '"' || c == '\'' then
        // A quoted run not following a name: skip it to its close.
        val q = c
        var k = i + 1
        while k < n && text.charAt(k) != q do k += 1
        i = if k < n then k + 1 else n
      else if c.isWhitespace then i += 1
      else if c == '=' then i += 1 // a stray `=`: skip it
      else
        // An attribute name, and its value when one follows.
        val aStart = i
        while i < n && !isAttrBoundary(text.charAt(i)) do i += 1
        val aEnd = i
        if aEnd > aStart then
          var vStart = -1
          var vEnd = -1
          var k = i
          while k < n && text.charAt(k).isWhitespace do k += 1
          if k < n && text.charAt(k) == '=' then
            k += 1
            while k < n && text.charAt(k).isWhitespace do k += 1
            if k < n && (text.charAt(k) == '"' || text.charAt(k) == '\'') then
              val q = text.charAt(k)
              vStart = k + 1
              var m = vStart
              while m < n && text.charAt(m) != q do m += 1
              vEnd = m
              i = if m < n then m + 1 else n
            else if k < n && text.charAt(k) != '>' then
              // An unquoted value: up to whitespace or the tag's close.
              vStart = k
              while k < n && !text.charAt(k).isWhitespace && text.charAt(k) != '>' do k += 1
              vEnd = k
              i = k
          attributes += XmlAttribute(aStart, aEnd, vStart, vEnd)
        else i += 1 // a stray char that is not a name: skip it

    XmlTag(
      start, end, name, nameStart, nameEnd,
      closing, selfClosing, attributes.toSeq, unterminated = !terminated
    )

  /** Whether `c` may appear in an element or attribute name. */
  private def isNameChar(c: Char): Boolean =
    c.isLetterOrDigit || c == '-' || c == '_' || c == ':' || c == '.'

  /** Whether `c` ends an attribute name: whitespace, `=`, `>`, `/` or a quote. */
  private def isAttrBoundary(c: Char): Boolean =
    c.isWhitespace || c == '=' || c == '>' || c == '/' || c == '"' || c == '\''

/**
 * One token of an XML document, as [[XmlScanner.scan]] reports it. Every
 * token carries its half-open character range (`start` inclusive, `end`
 * exclusive) in the document it was scanned from.
 */
sealed trait XmlToken:
  def start: Int
  def end: Int

/**
 * An element tag — `<note …>` or `</note>`.
 *
 * @param name the element's name
 * @param nameStart the name's range within the document
 * @param nameEnd
 * @param closing whether this is a closing tag (`</name>`)
 * @param selfClosing whether the tag closes itself (`<name … />`)
 * @param attributes the attributes in the tag, in order
 * @param unterminated whether the tag had no `>` before the end of the
 *   document — its range then runs to the end
 */
final case class XmlTag(
    start: Int,
    end: Int,
    name: String,
    nameStart: Int,
    nameEnd: Int,
    closing: Boolean,
    selfClosing: Boolean,
    attributes: Seq[XmlAttribute],
    unterminated: Boolean
) extends XmlToken

/** One attribute of a tag: its name's range and, when it has one, its value's. */
final case class XmlAttribute(nameStart: Int, nameEnd: Int, valueStart: Int, valueEnd: Int)

/**
 * A comment (`<!--` … `-->`).
 *
 * @param unterminated whether the comment had no `-->` before the end of the
 *   document — its range then runs to the end
 */
final case class XmlComment(start: Int, end: Int, unterminated: Boolean) extends XmlToken

/**
 * A processing instruction (`<?` … `?>`) or a declaration (`<!` … `>`).
 *
 * @param unterminated whether the construct had no close before the end of
 *   the document — its range then runs to the end
 */
final case class XmlDeclaration(start: Int, end: Int, unterminated: Boolean) extends XmlToken

/** A run of text between markup — what the document says. */
final case class XmlText(start: Int, end: Int) extends XmlToken