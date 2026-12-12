package osui.common

/**
 * The region of a [[UiBorder]] container that a child is placed into.
 *
 * Each case carries a stable integer code so the value can cross the JNI
 * boundary without every OS module having to map its own native constants.
 */
enum BorderRegion(val jniValue: Int):
  /** The top edge: spans the full width at the child's own height. */
  case North extends BorderRegion(0)
  /** The bottom edge: spans the full width at the child's own height. */
  case South extends BorderRegion(1)
  /** The right edge: the child's own width, at the band's full height. */
  case East extends BorderRegion(2)
  /** The left edge: the child's own width, at the band's full height. */
  case West extends BorderRegion(3)
  /** The middle: fills whatever space the other regions leave over. */
  case Center extends BorderRegion(4)

object BorderRegion:
  /** Decode a JNI integer back into a [[BorderRegion]]; unknown codes -> [[Center]]. */
  def fromJni(code: Int): BorderRegion = code match
    case 0 => North
    case 1 => South
    case 2 => East
    case 3 => West
    case _ => Center
