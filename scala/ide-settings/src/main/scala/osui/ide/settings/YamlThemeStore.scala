package osui.ide.settings

import osui.common.Appearance
import osui.common.Rgb
import osui.ide.Theme
import osui.ide.ThemeStore

import java.nio.charset.StandardCharsets
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.text.Normalizer
import java.util.Locale
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

/**
 * The YAML-backed [[ThemeStore]]: the theme files under `~/.aide/themes`,
 * read at boot and on every listing so a theme added or edited while the IDE
 * runs shows up without a restart.
 *
 * Each file is `<id>.yaml` — its name (minus the extension) is the theme's id,
 * the value of the `theme` settings key that selects it. The file itself carries
 * the display name, the appearance (`system` / `light` / `dark`) and the
 * editor's background and foreground colours, each a nested `red` / `green` /
 * `blue` / `alpha` map the [[Yaml]] reader flattens onto dotted keys.
 *
 * Discovery never throws: a missing directory lists nothing, and a file that
 * cannot be read or parsed — or that parses to something that is not a theme —
 * is skipped, so the IDE falls back to the built-ins rather than failing. A
 * colour component that is missing or unparseable falls back to the light
 * palette's, and an unknown appearance reads as [[Appearance.System]].
 *
 * @param dir the directory of theme files (`~/.aide/themes`)
 */
final class YamlThemeStore(val dir: Path) extends ThemeStore:

  override def themes: Seq[Theme] =
    if !Files.isDirectory(dir) then return Seq.empty
    val stream = Files.newDirectoryStream(dir, "*.yaml")
    try stream.iterator().asScala.toSeq.flatMap(parseFile)
    catch
      case t if NonFatal(t) => Seq.empty
    finally
      try stream.close()
      catch case t if NonFatal(t) => ()

  override def createTheme(displayName: String, template: Theme): Option[Path] =
    try
      val name = Option(displayName).map(_.trim).filter(_.nonEmpty)
      name.flatMap: title =>
        Files.createDirectories(dir)
        val reserved = existingIds ++ Theme.builtIns.map(_.id)
        val base = themeId(title)
        var suffix = 1
        var created: Option[Path] = None
        while created.isEmpty do
          val id = if suffix == 1 then base else s"$base-$suffix"
          suffix += 1
          if !reserved.contains(id) then
            val path = dir.resolve(s"$id.yaml")
            try
              Files.writeString(
                path,
                themeYaml(title, template),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE
              )
              created = Some(path)
            catch
              case _: FileAlreadyExistsException => ()
        created
    catch
      case t if NonFatal(t) => None

  private def existingIds: Set[String] =
    if !Files.isDirectory(dir) then Set.empty
    else
      val stream = Files.newDirectoryStream(dir, "*.yaml")
      try
        stream.iterator().asScala.map(_.getFileName.toString.stripSuffix(".yaml").toLowerCase(Locale.ROOT)).toSet
      finally stream.close()

  private def themeId(name: String): String =
    val normalized = Normalizer.normalize(name, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
    val id = new java.lang.StringBuilder()
    var separator = false
    var offset = 0
    while offset < normalized.length do
      val codePoint = normalized.codePointAt(offset)
      val kind = Character.getType(codePoint)
      if Character.isLetterOrDigit(codePoint) then
        if separator && id.length > 0 then id.append('-')
        id.appendCodePoint(codePoint)
        separator = false
      else if kind != Character.NON_SPACING_MARK &&
          kind != Character.COMBINING_SPACING_MARK &&
          kind != Character.ENCLOSING_MARK then
        separator = true
      offset += Character.charCount(codePoint)
    if id.length == 0 then "theme" else id.toString

  private def themeYaml(displayName: String, theme: Theme): String =
    def appearance = theme.appearance match
      case Appearance.Light => "light"
      case Appearance.Dark  => "dark"
      case _                => "system"
    def components(prefix: String, color: Rgb): Seq[(String, String)] =
      Seq(
        s"$prefix.red" -> color.red.toString,
        s"$prefix.green" -> color.green.toString,
        s"$prefix.blue" -> color.blue.toString,
        s"$prefix.alpha" -> color.alpha.toString
      )
    val values =
      Map("displayName" -> displayName, "appearance" -> appearance) ++
        components("background", theme.background) ++
        components("foreground", theme.foreground)
    Yaml.dump(values)

  /**
   * Read one theme file into a [[Theme]], or `None` when it cannot be read or
   * does not name itself. The id is the file name minus `.yaml`; the rest comes
   * from the file, each piece falling back to a safe default when absent.
   */
  private def parseFile(path: Path): Option[Theme] =
    try
      val flat = Yaml.parse(Files.readString(path, StandardCharsets.UTF_8))
      val name = path.getFileName.toString
      val id = name.stripSuffix(".yaml")
      if id.isEmpty then None
      else
        val displayName =
          flat.get("displayName").map(_.trim).filter(_.nonEmpty).getOrElse(id)
        val appearance = parseAppearance(flat.getOrElse("appearance", "system"))
        val background = parseColor(flat, "background", Theme.Light.background)
        val foreground = parseColor(flat, "foreground", Theme.Light.foreground)
        Some(Theme(id, displayName, appearance, background, foreground))
    catch
      case t if NonFatal(t) => None

  /** `light` / `dark` force those appearances; anything else follows the OS. */
  private def parseAppearance(value: String): Appearance =
    value.trim.toLowerCase match
      case "light" => Appearance.Light
      case "dark"  => Appearance.Dark
      case _       => Appearance.System

  /**
   * The colour under `prefix` (`background` / `foreground`), reading its
   * `red` / `green` / `blue` / `alpha` components and clamping them to the
   * unit range; a component that is missing or unparseable falls back to
   * `default`'s.
   */
  private def parseColor(
      flat: Map[String, String],
      prefix: String,
      default: Rgb
  ): Rgb =
    def component(key: String, fallback: Double): Double =
      flat
        .get(s"$prefix.$key")
        .flatMap(_.trim.toDoubleOption)
        .map(v => math.max(0.0, math.min(1.0, v)))
        .getOrElse(fallback)
    Rgb(
      component("red", default.red),
      component("green", default.green),
      component("blue", default.blue),
      component("alpha", default.alpha)
    )