package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Appearance

/**
 * The theme model and the built-in palettes, exercised as plain logic: the
 * three built-ins carry stable ids and the three appearances, the light and
 * dark palettes pair glyphs against the surface they sit on, and `byId` finds a
 * built-in by its id. No native UI is involved, so the suite needs no event
 * loop and no UI thread.
 */
class ThemeSpec extends AnyFlatSpec with Matchers:

  "Theme built-ins" should "be the three appearance options, in menu order" in:
    Theme.builtIns.map(_.id) shouldBe Seq("system", "light", "dark")
    Theme.builtIns.map(_.appearance) shouldBe Seq(
      Appearance.System,
      Appearance.Light,
      Appearance.Dark
    )

  it should "give each a display name" in:
    Theme.builtIns.foreach(t => t.displayName should not be empty)

  it should "draw dark glyphs on a light surface for the light theme" in:
    val light = Theme.Light
    Seq(light.background.red, light.background.green, light.background.blue)
      .foreach(_ should be > 0.5)
    Seq(light.foreground.red, light.foreground.green, light.foreground.blue)
      .foreach(_ should be < 0.5)

  it should "draw light glyphs on a dark surface for the dark theme" in:
    val dark = Theme.Dark
    Seq(dark.background.red, dark.background.green, dark.background.blue)
      .foreach(_ should be < 0.5)
    Seq(dark.foreground.red, dark.foreground.green, dark.foreground.blue)
      .foreach(_ should be > 0.5)

  it should "keep every palette component inside the unit range" in:
    Theme.builtIns.foreach: t =>
      Seq(t.background, t.foreground).foreach: c =>
        Seq(c.red, c.green, c.blue, c.alpha).foreach: v =>
          v should (be >= 0.0 and be <= 1.0)

  "Theme.byId" should "find a built-in by its id" in:
    Theme.byId("system") shouldBe Some(Theme.System)
    Theme.byId("light") shouldBe Some(Theme.Light)
    Theme.byId("dark") shouldBe Some(Theme.Dark)

  it should "answer None for an id no built-in carries" in:
    Theme.byId("ocean") shouldBe empty