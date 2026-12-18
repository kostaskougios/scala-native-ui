package osui.ide.settings

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Appearance
import osui.common.Rgb
import osui.ide.Theme

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * The theme store's discovery, driven directly (no host, no timer): the theme
 * files under a temp directory parse into themes, a corrupt or unreadable file
 * is skipped rather than thrown, a non-`.yaml` file is ignored, and a missing
 * directory lists nothing — the IDE falls back to the built-ins rather than
 * failing to boot.
 */
class YamlThemeStoreSpec extends AnyFlatSpec with Matchers:

  private def freshDir(): Path = Files.createTempDirectory("aide-themes")

  private def writeTheme(dir: Path, name: String, content: String): Unit =
    Files.writeString(dir.resolve(name), content, StandardCharsets.UTF_8)

  "YamlThemeStore" should "discover a theme file as a theme" in:
    val dir = freshDir()
    writeTheme(
      dir,
      "ocean.yaml",
      """displayName: Ocean
        |appearance: dark
        |background:
        |  red: 0.0
        |  green: 0.25
        |  blue: 0.5
        |foreground:
        |  red: 0.75
        |  green: 0.875
        |  blue: 1.0
        |""".stripMargin
    )
    val themes = new YamlThemeStore(dir).themes
    themes should have length 1
    val t = themes.head
    t.id shouldBe "ocean"
    t.displayName shouldBe "Ocean"
    t.appearance shouldBe Appearance.Dark
    t.background.red shouldBe (0.0 +- 0.0001)
    t.background.green shouldBe (0.25 +- 0.0001)
    t.background.blue shouldBe (0.5 +- 0.0001)
    t.foreground.red shouldBe (0.75 +- 0.0001)
    t.foreground.blue shouldBe (1.0 +- 0.0001)

  it should "use the file name, minus the extension, as the id" in:
    val dir = freshDir()
    writeTheme(dir, "my-theme.yaml", "appearance: light\n")
    val t = new YamlThemeStore(dir).themes.head
    t.id shouldBe "my-theme"
    // No display name in the file: the id stands in for it.
    t.displayName shouldBe "my-theme"

  it should "skip a file that is not valid yaml" in:
    val dir = freshDir()
    writeTheme(dir, "good.yaml", "displayName: Good\nappearance: light\n")
    writeTheme(dir, "bad.yaml", "this is not a yaml line\n")
    new YamlThemeStore(dir).themes.map(_.id) shouldBe Seq("good")

  it should "skip a file whose name is only the extension" in:
    val dir = freshDir()
    writeTheme(dir, ".yaml", "displayName: Hidden\n")
    new YamlThemeStore(dir).themes shouldBe empty

  it should "ignore files that are not .yaml" in:
    val dir = freshDir()
    writeTheme(dir, "notes.txt", "displayName: Notes\n")
    new YamlThemeStore(dir).themes shouldBe empty

  it should "list nothing when the directory does not exist" in:
    val store = new YamlThemeStore(freshDir().resolve("no-such-dir"))
    store.themes shouldBe empty

  it should "read an unknown appearance as system" in:
    val dir = freshDir()
    writeTheme(dir, "t.yaml", "appearance: sepia\n")
    new YamlThemeStore(dir).themes.head.appearance shouldBe Appearance.System

  it should "read light and dark appearances, however cased" in:
    val dir = freshDir()
    writeTheme(dir, "l.yaml", "appearance: LIGHT\n")
    writeTheme(dir, "d.yaml", "appearance: Dark\n")
    val byId = new YamlThemeStore(dir).themes.map(t => t.id -> t.appearance).toMap
    byId("l") shouldBe Appearance.Light
    byId("d") shouldBe Appearance.Dark

  it should "fall back to the light palette when no colours are given" in:
    val dir = freshDir()
    writeTheme(dir, "t.yaml", "displayName: T\n")
    val t = new YamlThemeStore(dir).themes.head
    t.background shouldBe Theme.Light.background
    t.foreground shouldBe Theme.Light.foreground

  it should "fall back per component when one colour component is absent" in:
    val dir = freshDir()
    writeTheme(dir, "t.yaml", "background:\n  red: 0.25\n")
    val bg = new YamlThemeStore(dir).themes.head.background
    bg.red shouldBe (0.25 +- 0.0001)
    bg.green shouldBe Theme.Light.background.green
    bg.blue shouldBe Theme.Light.background.blue

  it should "clamp an out-of-range colour component" in:
    val dir = freshDir()
    writeTheme(dir, "t.yaml", "background:\n  red: 1.7\n  green: -0.4\n")
    val bg = new YamlThemeStore(dir).themes.head.background
    bg.red shouldBe (1.0 +- 0.0001)
    bg.green shouldBe (0.0 +- 0.0001)

  it should "create a hand-editable theme seeded from the supplied palette" in:
    val store = new YamlThemeStore(freshDir())
    val source = Theme(
      "source",
      "Source",
      Appearance.Dark,
      Rgb(0.12, 0.23, 0.34, 0.8),
      Rgb(0.91, 0.82, 0.73, 1.0)
    )

    val path = store.createTheme("Ocean: Blue", source).get
    path.getFileName.toString shouldBe "ocean-blue.yaml"
    Files.readString(path, StandardCharsets.UTF_8) should include("displayName: \"Ocean: Blue\"")
    store.themes should contain (Theme(
      "ocean-blue",
      "Ocean: Blue",
      Appearance.Dark,
      source.background,
      source.foreground
    ))

  it should "make generated identifiers unique against built-ins and existing files" in:
    val dir = freshDir()
    writeTheme(dir, "ocean-blue.yaml", "not valid yaml\n")
    val store = new YamlThemeStore(dir)

    store.createTheme("Dark", Theme.Dark).get.getFileName.toString shouldBe "dark-2.yaml"
    store.createTheme("Ocean Blue", Theme.Light).get.getFileName.toString shouldBe
      "ocean-blue-2.yaml"

  it should "return no path for an empty name or an unwritable theme directory" in:
    val parent = freshDir()
    val blocked = parent.resolve("not-a-directory")
    Files.writeString(blocked, "file", StandardCharsets.UTF_8)

    new YamlThemeStore(freshDir()).createTheme("  ", Theme.Light) shouldBe empty
    new YamlThemeStore(blocked).createTheme("Blocked", Theme.Light) shouldBe empty