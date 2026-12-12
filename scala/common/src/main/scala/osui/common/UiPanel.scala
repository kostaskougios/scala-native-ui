package osui.common

/**
 * A container widget that groups other widgets — an `NSBox` on macOS, a
 * container panel on Windows, a `GtkBox`/`GtkFrame` on Linux.
 *
 * A panel is the generic container: it is itself placed inside a window (or
 * another container) and holds child widgets, which are parented into it the
 * same way they are parented into a [[UiWindow]]. It fires no events of its
 * own — it is the surface other widgets are laid out on.
 */
trait UiPanel extends UiContainer
