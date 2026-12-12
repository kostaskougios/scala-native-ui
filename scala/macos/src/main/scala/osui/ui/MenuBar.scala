package osui.ui

import osui.common.UiMenuBar
import osui.common.UiMenu
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * The application menu bar — the bar of named menus across the top of the
 * screen: an `NSMenu` installed as `NSApp.mainMenu` on macOS, a menu bar
 * attached to a window on Windows, a `GtkMenuBar` on Linux.
 *
 * On macOS the menu bar is application-global: there is exactly one and every
 * window shares it, so the per-window menu of other toolkits is this one bar.
 *
 * Like a [[Timer]] a menu bar is headless: it has no geometry and no parent of
 * its own — it belongs to the application, not to a window. Its structure is its
 * top-level menus, in the order they were added: [[addMenu]] appends a named
 * menu and returns it, [[removeMenu]] takes one back out, and [[menus]] reports
 * them all. A menu's items are layered on in a later step.
 */
final class MenuBar private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiMenuBar with DisposableSupport:

  /** The bar's top-level menus, in the order they were added. */
  private val menusList = ArrayBuffer.empty[Menu]

  // Disposal cascades: the bar's menus go first, then the bar itself.
  override def dispose(): Unit =
    menusList.synchronized(menusList.foreach(_.dispose()))
    super.dispose()

  override def id: Long = componentId

  override def menus: Seq[UiMenu] = menusList.synchronized(menusList.toSeq)

  /** Append a top-level menu named `title` to the bar and return it. */
  override def addMenu(title: String): Menu = menusList.synchronized:
    val handle = bridge.nMenuBarAddMenu(nativeHandle, title)
    val menu = new Menu(handle, bridge, WidgetIds.next())
    menusList += menu
    menu

  /**
   * Remove a top-level menu from the bar. A menu the bar does not hold — one
   * that was already removed, or that belongs to another bar — is left alone.
   */
  override def removeMenu(menu: UiMenu): Unit = menusList.synchronized:
    val idx = menusList.indexWhere(_ eq menu)
    if idx >= 0 then
      bridge.nMenuBarRemoveMenu(nativeHandle, menusList(idx).nativeHandle)
      menusList.remove(idx)

object MenuBar:
  /**
   * Create the application menu bar and install it as the app's main menu. On
   * macOS the menu bar is application-global, so this is the one bar every
   * window shares; creating a second bar makes it the main menu in turn, while
   * the first stays usable but detached.
   */
  def create(): MenuBar =
    val bridge = Ui.nativeBridge
    val handle = bridge.nMenuBarCreate()
    new MenuBar(handle, bridge, WidgetIds.next())