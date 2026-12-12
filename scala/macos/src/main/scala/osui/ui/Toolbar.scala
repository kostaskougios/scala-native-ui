package osui.ui

import osui.common.UiToolbar
import osui.common.UiToolbarItem
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * A toolbar — a row of items carried by a window, the way a window's toolbar
 * sits beneath its title bar: an `NSToolbar` attached with `window.toolbar` on
 * macOS, a toolbar window on Windows, a `GtkToolbar` on Linux.
 *
 * Unlike a view-parented widget a toolbar is window-attached: it belongs to a
 * window rather than being parented into a view, so it carries no geometry of
 * its own. Its structure is its items, in the order they were added: [[addItem]]
 * appends a named item and returns it, [[removeItem]] takes one back out, and
 * [[items]] reports them all. Each item is a clickable button; activating one
 * fires its action event.
 */
final class Toolbar private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiToolbar with DisposableSupport:

  /** The toolbar's items, in the order they were added. */
  private val itemsList = ArrayBuffer.empty[ToolbarItem]

  // Disposal cascades: the toolbar's items go first, then the toolbar itself.
  override def dispose(): Unit =
    itemsList.synchronized(itemsList.foreach(_.dispose()))
    super.dispose()

  override def id: Long = componentId

  override def items: Seq[UiToolbarItem] = itemsList.synchronized(itemsList.toSeq)

  /** Append an item named `title` to the toolbar and return it. */
  override def addItem(title: String): ToolbarItem = itemsList.synchronized:
    val handle = bridge.nToolbarAddItem(nativeHandle, title)
    val item = new ToolbarItem(handle, bridge, WidgetIds.next())
    itemsList += item
    item

  /**
   * Remove an item from the toolbar. An item the toolbar does not hold — one
   * that was already removed, or that belongs to another toolbar — is left alone.
   */
  override def removeItem(item: UiToolbarItem): Unit = itemsList.synchronized:
    val idx = itemsList.indexWhere(_ eq item)
    if idx >= 0 then
      bridge.nToolbarRemoveItem(nativeHandle, itemsList(idx).nativeHandle)
      itemsList.remove(idx)

  override def isVisible: Boolean = bridge.nToolbarIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nToolbarSetVisible(nativeHandle, visible)

object Toolbar:
  /**
   * Create a toolbar and attach it to `window`. The toolbar is window-attached:
   * it sits beneath the window's title bar rather than being parented into a
   * view, so it carries no bounds of its own.
   */
  def create(window: Window): Toolbar =
    val bridge = Ui.nativeBridge
    val handle = bridge.nToolbarCreate(window.nativeHandle)
    new Toolbar(handle, bridge, WidgetIds.next())