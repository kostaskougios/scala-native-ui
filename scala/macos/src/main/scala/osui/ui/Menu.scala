package osui.ui

import osui.common.UiMenu
import osui.common.UiMenuRadioGroup
import osui.common.UiMenuItem
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * A top-level menu in the menu bar — an `NSMenuItem` carrying its own submenu
 * on macOS, a popup menu on Windows, a `GtkMenu` on Linux.
 *
 * A menu is created by [[MenuBar.addMenu]] and taken back out by
 * [[MenuBar.removeMenu]]; it exists as part of the bar it was added to. Its
 * title is the label the bar shows for it, and writing the title renames it.
 *
 * What the menu drops down is its [[items]]: plain [[MenuItem]] lines,
 * separator lines, tickable [[CheckMenuItem check items]] and the mutually
 * exclusive [[RadioMenuItem radio items]] of a [[MenuRadioGroup]]. They are
 * added in order and reported back in that order, so the dropdown mirrors the
 * order they were added.
 */
final class Menu private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiMenu with DisposableSupport:

  /**
   * The menu's dropdown entries: the Scala wrapper plus its native handle,
   * which the item traits do not carry. Kept in the order they were added.
   */
  private val entries = ArrayBuffer.empty[(UiMenuItem, Long)]

  // Disposal cascades: the menu's items go first, then the menu itself.
  override def dispose(): Unit =
    entries.synchronized(entries.foreach(_._1.dispose()))
    super.dispose()

  override def id: Long = componentId

  override def title: String = bridge.nMenuGetTitle(nativeHandle)
  override def title_=(s: String): Unit = bridge.nMenuSetTitle(nativeHandle, s)

  /**
    * Set the submenu (the dropdown)'s title — the label the bar renders for the
    * application menu. On macOS the first top-level menu is the application
    * menu, and the bar renders it from its submenu's title, falling back to the
    * process name when it is empty.
    */
  def setSubmenuTitle(s: String): Unit = bridge.nMenuSetSubmenuTitle(nativeHandle, s)

  override def items: Seq[UiMenuItem] =
    entries.synchronized(entries.map(_._1).toSeq)

  /** Append a plain menu item named `title` and return it. */
  override def addItem(title: String): MenuItem = entries.synchronized:
    val handle = bridge.nMenuAddItem(nativeHandle, title)
    val item = new MenuItem(handle, bridge, WidgetIds.next())
    entries += ((item, handle))
    item

  /** Append a separator line to the menu and return it. */
  override def addSeparator(): MenuItem = entries.synchronized:
    val handle = bridge.nMenuAddSeparator(nativeHandle)
    val item = new MenuItem(handle, bridge, WidgetIds.next())
    entries += ((item, handle))
    item

  /**
   * Append a submenu named `title` to the menu and return it. The submenu is
   * itself a [[Menu]]: its own items — and further submenus — are added through
   * the very same API, so a menu tree of any depth can be built. Like the bar
   * it hangs from, a submenu lives for the lifetime of the menu bar and is not
   * separately disposed.
   */
  override def addSubmenu(title: String): Menu =
    val handle = bridge.nMenuAddSubmenu(nativeHandle, title)
    new Menu(handle, bridge, WidgetIds.next())

  /**
   * Append a tickable check item named `title` and return it. `checked` is its
   * initial state.
   */
  override def addCheckItem(title: String, checked: Boolean): CheckMenuItem =
    entries.synchronized:
      val handle = bridge.nMenuAddCheckItem(nativeHandle, title, checked)
      val item = new CheckMenuItem(handle, bridge, WidgetIds.next())
      entries += ((item, handle))
      item

  /**
   * Create an empty radio group whose members this menu will host. The group
   * owns the exclusivity: selecting one of its radio items clears the others.
   */
  override def addRadioGroup(): MenuRadioGroup = MenuRadioGroup.create()

  /**
   * Append a radio item named `title` to the menu and make it a member of
   * `group`. `selected` is its initial selection; the group keeps at most one
   * member selected.
   */
  override def addRadioItem(
      title: String,
      group: UiMenuRadioGroup,
      selected: Boolean
  ): RadioMenuItem = entries.synchronized:
    val handle = bridge.nMenuAddRadioItem(nativeHandle, title, selected)
    val item = new RadioMenuItem(handle, bridge, WidgetIds.next())
    entries += ((item, handle))
    group match
      case g: MenuRadioGroup => g.adopt(item)
      case _ => ()
    item

  /**
   * Remove an item from the menu. An item the menu does not hold — one that
   * was already removed, or that belongs to another menu — is left alone.
   */
  override def removeItem(item: UiMenuItem): Unit = entries.synchronized:
    val idx = entries.indexWhere(_._1 eq item)
    if idx >= 0 then
      bridge.nMenuRemoveItem(nativeHandle, entries(idx)._2)
      entries.remove(idx)