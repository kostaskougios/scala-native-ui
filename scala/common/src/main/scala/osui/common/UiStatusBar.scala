package osui.common

/**
 * A status bar — a strip along the bottom of a window that carries a status
 * message.
 *
 * Like the [[UiToolbar]] a status bar is window-attached: it belongs to a
 * window rather than being parented into a view, so it carries no geometry of
 * its own — it is pinned to the bottom of the window and stretched to the
 * window's width. Its content is its message: [[message]] reads the text the
 * bar shows, and writing it replaces it.
 *
 * AppKit has no dedicated per-window status bar, so on macOS the bridge builds
 * one from a container view pinned to the bottom of the window's content view
 * holding a label that carries the message. The other toolkits carry a
 * window-level status strip.
 */
trait UiStatusBar extends UiDisposable:
  /** Stable identifier for this status bar. */
  def id: Long

  /** The status message the bar shows. */
  def message: String
  def message_=(s: String): Unit

  /** Whether the bar is currently shown. */
  def isVisible: Boolean

  /** Show or hide the bar. */
  def setVisible(visible: Boolean): Unit