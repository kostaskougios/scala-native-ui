package osui.ide.settings

import scala.collection.mutable

/**
 * A hand-written YAML subset — no external dependencies — enough for the IDE's
 * two configuration files: nested maps, scalars and comments.
 *
 * The reader ([[parse]]) understands the block-mapping form the settings and
 * keys files are written in: `key: value` lines, nesting by indentation,
 * `#` comments (whole-line or trailing after a space), and single- or
 * double-quoted scalars (with the usual escapes: `\"`, `\\` and `''`). Nested
 * mappings are flattened onto dotted keys (`editor:` over `fontSize: 14` reads
 * as `editor.fontSize`), which is the shape the settings service reports.
 * Anything the subset does not cover — sequences, anchors, multi-line scalars —
 * is a parse failure ([[YamlParseException]]), and the stores fall back to
 * their defaults rather than crash on a file they cannot read.
 *
 * The writer ([[dump]]) takes the flat dotted-key map and re-nests it, so a
 * saved file reads back through the reader to the same map (the round trip
 * [[YamlSpec]] pins down), under a header comment that says the file is
 * hand-editable.
 */
object Yaml:

  /** Thrown when a document is not within the supported subset. */
  final class YamlParseException(message: String) extends RuntimeException(message)

  /**
   * Parse a YAML document into a flat map of dotted keys to string values.
   * An empty (or comment-only) document is the empty map; a duplicate key is
   * the later value. Throws [[YamlParseException]] on anything malformed: a
   * line without a `:`, a tab in the indentation, an unterminated quote, or
   * content trailing a quoted value.
   */
  def parse(text: String): Map[String, String] =
    val out = mutable.LinkedHashMap.empty[String, String]
    // (indent, key segment) pairs, innermost last; the root sentinel at -1 is
    // never popped, so the stack always has a parent to attach to.
    val stack = mutable.ArrayBuffer.empty[(Int, String)]
    stack += ((-1, ""))

    text.split("\n", -1).foreach: rawLine =>
      val line = rawLine.stripSuffix("\r")
      // A tab anywhere in the leading whitespace is outside the subset: block
      // indentation is counted in spaces only.
      val leading = line.takeWhile(c => c == ' ' || c == '\t')
      if leading.contains('\t') then throw new YamlParseException("tab in indentation")
      val indent = leading.length
      val content = line.drop(indent)
      if content.isEmpty || content.startsWith("#") then () // blank or comment
      else
        val colon = content.indexOf(':')
        if colon < 0 then
          throw new YamlParseException(s"expected 'key: value': $content")
        val key = unquote(content.substring(0, colon).trim)
        if key.isEmpty then throw new YamlParseException(s"empty key: $content")
        val value = parseValue(content.substring(colon + 1).trim, content)

        // Attach under the innermost open level shallower than this line's.
        while stack.length > 1 && stack.last._1 >= indent do stack.remove(stack.length - 1)
        val prefix = stack.tail.map(_._2).mkString(".")
        val fullKey = if prefix.isEmpty then key else s"$prefix.$key"
        out.update(fullKey, value)
        stack += ((indent, key))

    // A key that another key extends (`editor` over `editor.fontSize`) is a
    // mapping node, not a value of its own — the empty value it carries is an
    // artefact of the block form, and reads as no key at all.
    out.filter { (key, _) =>
      !out.keys.exists(other => other != key && other.startsWith(s"$key."))
    }.toMap

  /**
   * Dump a flat dotted-key map as a nested YAML document: the keys re-nested
   * under a header comment, children sorted alphabetically at every level.
   * Values that would not read back as themselves (empty, containing `:`, `#`,
   * quotes, backslashes or edge spaces) are written quoted.
   */
  def dump(values: Map[String, String]): String =
    val sb = new StringBuilder
    sb.append("# AIDE settings — hand-editable; the IDE reloads changes automatically.\n")
    if values.isEmpty then return sb.toString

    // A trie of the key segments, so the nested form is emitted in one pass.
    final class Node:
      val children = mutable.LinkedHashMap.empty[String, Node]
      var value: Option[String] = None

    val root = new Node
    values.toSeq.sortBy(_._1).foreach: (key, value) =>
      var node = root
      key.split("""\.""", -1).foreach: segment =>
        if segment.isEmpty then throw new YamlParseException(s"empty key segment in: $key")
        node = node.children.getOrElseUpdate(segment, new Node)
      node.value = Some(value)

    def emit(node: Node, indent: Int): Unit =
      node.children.toSeq.sortBy(_._1).foreach: (segment, child) =>
        val pad = "  " * indent
        child.value match
          case Some(v) => sb.append(s"$pad$segment: ${quoteIfNeeded(v)}\n")
          case None =>
            sb.append(s"$pad$segment:\n")
            emit(child, indent + 1)

    emit(root, 0)
    sb.toString

  // --- value parsing ------------------------------------------------------------

  /**
   * The value part of a `key: value` line: empty or comment-only is the empty
   * string; a quoted scalar is unescaped (and must be the whole value); an
   * unquoted scalar runs to the end of the line, minus a trailing `#` comment
   * (a `#` only starts a comment when preceded by a space, so `a#b` survives).
   */
  private def parseValue(rest: String, line: String): String =
    if rest.isEmpty || rest.startsWith("#") then ""
    else if rest.startsWith("\"") || rest.startsWith("'") then
      val (value, after) = unescapeQuoted(rest)
      val trailing = after.trim
      if trailing.nonEmpty && !trailing.startsWith("#") then
        throw new YamlParseException(s"content trailing a quoted value: $line")
      value
    else
      val commentAt = rest.indexOf(" #")
      if commentAt >= 0 then rest.substring(0, commentAt).trim else rest

  /**
   * Read a quoted scalar at the start of `text`: the closing quote (with the
   * subset's escapes honoured — `\"` and `\\` in double quotes, `''` in single)
   * and whatever follows it.
   */
  private def unescapeQuoted(text: String): (String, String) =
    val q = text.charAt(0)
    val sb = new StringBuilder
    var i = 1
    var closed = false
    var rest = ""
    while !closed && i < text.length do
      val c = text.charAt(i)
      if q == '"' && c == '\\' && i + 1 < text.length then
        val next = text.charAt(i + 1)
        if next == '"' || next == '\\' then
          sb.append(next)
          i += 2
        else
          sb.append(c)
          i += 1
      else if q == '\'' && c == '\'' && i + 1 < text.length && text.charAt(i + 1) == '\'' then
        sb.append('\'')
        i += 2
      else if c == q then
        closed = true
        i += 1
        rest = text.substring(i)
      else
        sb.append(c)
        i += 1
    if !closed then throw new YamlParseException("unterminated quoted value")
    (sb.toString, rest)

  /** Strip matching quotes off a key, unescaping as [[unescapeQuoted]] does. */
  private def unquote(token: String): String =
    if token.length >= 2 &&
       ((token.startsWith("\"") && token.endsWith("\"")) ||
         (token.startsWith("'") && token.endsWith("'")))
    then unescapeQuoted(token)._1
    else token

  // --- value writing ---------------------------------------------------------------

  /** Quote `value` only when the raw form would not read back as itself. */
  private def quoteIfNeeded(value: String): String =
    val needsQuoting =
      value.isEmpty ||
        value.exists(c => c == '"' || c == '\\' || c == ':' || c == '#') ||
        value != value.trim
    if !needsQuoting then value
    else "\"" + value.flatMap(c => if c == '"' || c == '\\' then "\\" + c else c.toString) + "\""