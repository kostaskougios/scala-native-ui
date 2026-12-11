package osui.ui

import osui.common.UiMenu
import osui.macos.JniBridge

/**
 * A top-level menu in the menu bar — an `NSMenuItem` carrying its own submenu
 * on macOS, a popup menu on Windows, a `GtkMenu` on Linux.
 *
 * A menu is created by [[MenuBar.addMenu]] and taken back out by
 * [[MenuBar.removeMenu]]; it exists as part of the bar it was added to. Its
 * title is the label the bar shows for it, and writing the title renames it.
 * What the menu drops down — its items, separators, check items and radio
 * groups — is layered on in a later step, so a freshly created menu drops down
 * an empty list for now.
 */
final class Menu private[osui] (
    private[osui] val nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiMenu:

  override def id: Long = componentId

  override def title: String = bridge.nMenuGetTitle(nativeHandle)
  override def title_=(s: String): Unit = bridge.nMenuSetTitle(nativeHandle, s)