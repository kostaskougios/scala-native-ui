package osui.ide

import osui.common.Appearance
import osui.common.Rgb

/**
 * A named palette the IDE's surfaces draw with: the window appearance to force
 * and the editor and tab header background and foreground colours.
 *
 * A theme is the unit the theming system switches between. Three are built in
 * ([[Theme.System]], [[Theme.Light]], [[Theme.Dark]]) so the IDE is usable out
 * of the box — following the OS appearance, or forcing light or dark — and more
 * live as YAML files under `~/.aide/themes/<id>.yaml`, discovered by a
 * [[ThemeStore]] a plugin registers with the host.
 *
 * @param id the theme's stable identifier — the file name a user theme is
 *   stored under, and the value of the `theme` settings key that selects it
 * @param displayName the label the Themes menu shows
 * @param appearance the window appearance the theme forces: [[Appearance.System]]
 *   follows the OS, [[Appearance.Light]] / [[Appearance.Dark]] override it
 * @param background the document and tab header background colour
 * @param foreground the document text and tab header label colour
 */
final case class Theme(
    id: String,
    displayName: String,
    appearance: Appearance,
    background: Rgb,
    foreground: Rgb
)

object Theme:

  // The built-in palettes. Light is the document's natural drawing (white on
  // black); dark is a near-black surface with near-white glyphs, legible on a
  // window forced to the dark appearance. The system theme carries the light
  // palette as its stored colours — the host resolves the dark pair when the
  // OS appearance is dark (see the host's theme application).
  private val LightBackground = Rgb(1.00, 1.00, 1.00, 1.0)
  private val LightForeground = Rgb(0.00, 0.00, 0.00, 1.0)
  private val DarkBackground = Rgb(0.12, 0.12, 0.12, 1.0)
  private val DarkForeground = Rgb(0.90, 0.90, 0.90, 1.0)

  /** Follow the OS appearance; the palette adapts to light or dark. */
  val System: Theme =
    Theme("system", "System", Appearance.System, LightBackground, LightForeground)

  /** Force the light appearance, whatever the OS is set to. */
  val Light: Theme =
    Theme("light", "Light", Appearance.Light, LightBackground, LightForeground)

  /** Force the dark appearance, whatever the OS is set to. */
  val Dark: Theme =
    Theme("dark", "Dark", Appearance.Dark, DarkBackground, DarkForeground)

  /** The built-in themes, in the order the Themes menu lists them. */
  val builtIns: Seq[Theme] = Seq(System, Light, Dark)

  /** The built-in theme with `id`, when there is one. */
  def byId(id: String): Option[Theme] = builtIns.find(_.id == id)

  /** The dark pair the system theme resolves to when the OS appearance is dark. */
  private[ide] val darkBackground: Rgb = DarkBackground
  private[ide] val darkForeground: Rgb = DarkForeground