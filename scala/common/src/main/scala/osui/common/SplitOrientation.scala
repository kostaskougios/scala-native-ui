package osui.common

/**
 * The orientation of a [[UiSplitPane]] — the way its panes are arranged.
 *
 * Each case carries a stable integer code so the value can cross the JNI
 * boundary without every OS module having to map its own native constants.
 */
enum SplitOrientation(val jniValue: Int):
  /** The panes sit side by side and the divider runs vertically. */
  case Horizontal extends SplitOrientation(0)
  /** The panes are stacked and the divider runs horizontally. */
  case Vertical extends SplitOrientation(1)
