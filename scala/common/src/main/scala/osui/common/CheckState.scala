package osui.common

/**
 * The state of a check box.
 *
 * Every UI toolkit that has a check box also has a third, undecided state
 * (`NSControlStateValueMixed` on macOS, `BSTriState` on Windows,
 * `GTK_STATE_INDETERMINATE` on Linux), so tri-state is part of the common API
 * rather than a per-OS extra.
 */
enum CheckState(val jniValue: Int):
  /** Unticked. */
  case Off extends CheckState(0)
  /** Ticked. */
  case On extends CheckState(1)
  /**
   * Ticked but shown greyed out — the conventional way to say "some, but not
   * all" for a parent of a group. Only meaningful on controls that support it.
   */
  case Mixed extends CheckState(2)

  /** Whether this state represents a ticked box (on or mixed). */
  def isTicked: Boolean = this != Off

object CheckState:
  /** Decode a JNI integer back into a [[CheckState]]; unknown codes -> [[Off]]. */
  def fromJni(code: Int): CheckState = code match
    case 1 => On
    case 2 => Mixed
    case _ => Off
