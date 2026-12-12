package osui.ui

import osui.common.UiContextMenu
import osui.common.UiMenuRadioGroup
import osui.common.UiMenuItem
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * A pop-up / context menu — a menu that appears where the user asks for it
 * (typically a right-click on a widget) rather than hanging from the menu bar:
 * an `NSMenuItem` carrying a submenu on macOS, a context menu on Windows, a
 * `GtkMenu` on Linux.
 *
 * A context menu is created by [[ContextMenu.create]] and attached to a widget
 * with `widget.contextMenu = Some(menu)`; right-clicking that widget pops it
 * up. It can also be shown on demand, at a point, with [[popUp]].
 *
 * What the menu pops up with is its [[items]]: plain [[MenuItem]] lines,
 * separator lines, tickable [[CheckMenuItem check items]] and the mutually
 * exclusive [[RadioMenuItem radio items]] of a [[MenuRadioGroup]] — the same
 * items a menu-bar [[Menu]] carries. They are added in order and reported back
 * in that order, so the pop-up mirrors the order they were added.
 */
final class ContextMenu private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiContextMenu with DisposableSupport:

  /**
   * The menu's entries: the Scala wrapper plus its native handle, which the
   * item traits do not carry. Kept in the order they were added.
   */
  private val entries = ArrayBuffer.empty[(UiMenuItem, Long)]

  // Disposal cascades: the menu's items go first, then the menu itself.
  override def dispose(): Unit =
    entries.synchronized(entries.foreach(_._1.dispose()))
    super.dispose()

  override def id: Long = componentId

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

  /**
   * Pop the menu up at the point (`x`, `y`) and block until it is dismissed.
   * The point is relative to the widget the menu is attached to; a menu that
   * is not attached pops up at (`x`, `y`) in screen coordinates.
   */
  override def popUp(x: Int, y: Int): Unit =
    bridge.nContextMenuPopUp(nativeHandle, x, y)

object ContextMenu:
  /**
   * Create a context menu. It is installed in no bar and attached to no
   * widget yet: [[osui.common.UiComponent.contextMenu_=]] is what attaches it
   * to a widget, and [[popUp]] is what shows it on demand.
   */
  def create(): ContextMenu =
    val bridge = Ui.nativeBridge
    val handle = bridge.nContextMenuCreate()
    new ContextMenu(handle, bridge, WidgetIds.next())