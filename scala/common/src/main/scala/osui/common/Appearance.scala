package osui.common

/**
 * The visual appearance a surface follows.
 *
 * Each case carries a stable integer code so the value can cross the JNI
 * boundary without every OS module having to map its own native appearance
 * values (`NSAppearance` names on macOS, the Win32 / GTK equivalents).
 */
enum Appearance(val jniValue: Int):
  /** Follow the OS's current appearance (light or dark, as the system is set). */
  case System extends Appearance(0)
  /** Force the light appearance, regardless of the OS setting. */
  case Light extends Appearance(1)
  /** Force the dark appearance, regardless of the OS setting. */
  case Dark extends Appearance(2)

object Appearance:
  /** Decode a JNI integer back into an [[Appearance]]; unknown codes -> [[System]]. */
  def fromJni(code: Int): Appearance = code match
    case 1 => Light
    case 2 => Dark
    case _ => System