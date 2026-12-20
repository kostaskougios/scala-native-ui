package osui.ide.xml

import osui.ide.DocumentAnalyzer
import osui.ide.IdeProblem
import osui.ide.ProblemSeverity

import java.nio.file.Path
import scala.collection.mutable

/** Reports structural XML errors using the same forgiving scanner as the editor. */
object XmlAnalyzer extends DocumentAnalyzer:
  override val source: String = XmlPlugin.PluginId

  override def analyze(text: String, path: Option[Path]): Seq[IdeProblem] =
    val open = mutable.ArrayBuffer.empty[XmlTag]
    val found = mutable.ArrayBuffer.empty[IdeProblem]

    def add(message: String, offset: Int): Unit =
      val safeOffset = math.max(0, math.min(offset, text.length))
      val before = text.substring(0, safeOffset)
      val line = before.count(_ == '\n') + 1
      val lastBreak = before.lastIndexOf('\n')
      val column = safeOffset - lastBreak
      found += IdeProblem(
        source,
        message,
        ProblemSeverity.Error,
        path,
        Some(line),
        Some(column),
        Some(safeOffset)
      )

    XmlScanner.scan(text).foreach:
      case tag: XmlTag if tag.unterminated => add(s"unterminated tag <${tag.name}>", tag.start)
      case comment: XmlComment if comment.unterminated => add("unterminated comment", comment.start)
      case declaration: XmlDeclaration if declaration.unterminated =>
        add("unterminated declaration", declaration.start)
      case tag: XmlTag if tag.closing =>
        if open.isEmpty then add(s"closing tag </${tag.name}> has no opening tag", tag.start)
        else
          val matching = open.lastIndexWhere(_.name == tag.name)
          if matching < 0 then add(s"closing tag </${tag.name}> has no opening tag", tag.start)
          else if matching != open.length - 1 then
            add(s"closing tag </${tag.name}> does not match <${open.last.name}>", tag.start)
            while open.length > matching do open.remove(open.length - 1)
          else open.remove(open.length - 1)
      case tag: XmlTag if !tag.selfClosing => open += tag
      case _ => ()

    open.reverseIterator.foreach(tag => add(s"unclosed tag <${tag.name}>", tag.start))
    found.toSeq
