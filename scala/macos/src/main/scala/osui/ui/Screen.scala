package osui.ui

import osui.common.Rectangle
import osui.common.UiScreen

/**
 * A screen — one connected display surface, snapshotted when read.
 *
 * A screen is an environment fact, not a widget: AppKit owns the NSScreen
 * objects and there is no native handle to hold — [[Screens.all]] reads the
 * toolkit's report and snapshots it into these values, so a screen is
 * identified by what it reports (name, bounds, scale factor, main) rather
 * than by a handle. Two reads of the same screen produce equal values.
 */
final case class Screen(
    name: String,
    bounds: Rectangle,
    scaleFactor: Double,
    isMain: Boolean
) extends UiScreen