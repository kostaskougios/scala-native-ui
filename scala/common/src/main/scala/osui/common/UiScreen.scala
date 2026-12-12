package osui.common

/**
 * A screen — one connected display surface in a multi-monitor setup.
 *
 * A screen is an environment fact, not a widget: it is not created, carries
 * no native handle of its own and is never disposed — the toolkit owns the
 * display surfaces, and the platform module snapshots what they report into
 * values implementing this trait. A screen is identified by what it reports
 * (name, bounds, scale factor, main), so two reads of the same screen
 * produce equal values.
 *
 * The bounds are in screen coordinates, in the toolkit's convention (AppKit's
 * origin is the bottom-left of the main screen, and a screen placed to its
 * left or below has a negative origin). The scale factor is the toolkit's DPI
 * awareness: pixels per point (2.0 on a Retina display).
 */
trait UiScreen:
  /** The screen's name — its localised name where the toolkit has one. */
  def name: String

  /** The screen's frame in screen coordinates. */
  def bounds: Rectangle

  /** The screen's backing scale factor — pixels per point (DPI awareness). */
  def scaleFactor: Double

  /** Whether the screen hosts the menu bar — the "main" screen. */
  def isMain: Boolean