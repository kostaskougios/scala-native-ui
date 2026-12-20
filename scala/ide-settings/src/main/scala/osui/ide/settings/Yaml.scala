package osui.ide.settings

import scala.collection.mutable
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml as SnakeYaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import scala.jdk.CollectionConverters.*

/**
 * YAML parsing for the IDE's settings maps, backed by SnakeYAML's safe
 * constructor. Parsed mappings are flattened to dotted keys for the settings
 * SPI; sequence items use numeric key segments.
 *
 * The parser supports standard YAML documents; mapping paths become dotted
 * keys (`editor.fontSize`) and sequence positions become numeric segments.
 * The settings API continues to expose scalar values, while session layouts
 * use SnakeYAML directly to preserve their nested maps and lists.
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
    text.split("\n", -1).foreach: line =>
      val leading = line.takeWhile(c => c == ' ' || c == '\t')
      if leading.contains('\t') then throw new YamlParseException("tab in indentation")
    val out = mutable.LinkedHashMap.empty[String, String]
    val loader = new SnakeYaml(new SafeConstructor(new LoaderOptions))
    val document = try loader.load[Any](text)
    catch case e: org.yaml.snakeyaml.error.YAMLException =>
      throw new YamlParseException(Option(e.getMessage).getOrElse("invalid YAML"))
    def visit(value: Any, prefix: String): Unit = value match
      case null => out.update(prefix, "")
      case map: java.util.Map[?, ?] =>
        map.asScala.foreach: (key, child) =>
          val path = if prefix.isEmpty then key.toString else s"$prefix.${key.toString}"
          visit(child, path)
      case seq: java.util.List[?] =>
        seq.asScala.zipWithIndex.foreach { case (child, index) => visit(child, s"$prefix.$index") }
      case scalar => out.update(prefix, scalar.toString)
    document match
      case null => Map.empty
      case _: java.util.Map[?, ?] => visit(document, ""); out.toMap
      case other => throw new YamlParseException(s"expected 'key: value' mapping, got $other")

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
