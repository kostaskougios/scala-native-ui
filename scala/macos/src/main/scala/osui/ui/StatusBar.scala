package osui.ui

import osui.common.UiStatusBar
import osui.common.WidgetIds
import osui.macos.JniBridge

/**
 * A status bar — a strip along the bottom of a window that carries a status
 * message: a container view pinned to the bottom of the window's content view
 * on macOS (AppKit has no dedicated per-window status bar), holding a label
 * that shows the message.
 *
 * Like the [[Toolbar]] a status bar is window-attached: it belongs to the
 * window rather than being parented into a view, so it carries no bounds of
 * its own — it is pinned to the bottom of the window and stretched to the
 * window's width. Its content is its message: [[message]] reads the text the
 * bar shows, and writing it replaces it.
 */
final class StatusBar private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiStatusBar with DisposableSupport:

  override def id: Long = componentId

  override def message: String = bridge.nStatusBarGetMessage(nativeHandle)
  override def message_=(s: String): Unit = bridge.nStatusBarSetMessage(nativeHandle, s)

  override def isVisible: Boolean = bridge.nStatusBarIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nStatusBarSetVisible(nativeHandle, visible)

object StatusBar:
  /**
   * Create a status bar and attach it to `window`. The bar is pinned to the
   * bottom of the window and stretched to its width; it carries no bounds of
   * its own.
   */
  def create(window: Window): StatusBar =
    val bridge = Ui.nativeBridge
    val handle = bridge.nStatusBarCreate(window.nativeHandle)
    new StatusBar(handle, bridge, WidgetIds.next())