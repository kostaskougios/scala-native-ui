package osui.common

/**
 * A toolbar — a row of items carried by a window, the way a window's toolbar
 * sits beneath its title bar.
 *
 * Unlike a view-parented widget a toolbar is window-attached: it belongs to a
 * window rather than being parented into a view, so it carries no geometry of
 * its own and is not a [[UiContainer]]. Its structure is its items, in the order
 * they were added: [[addItem]] appends a named item and returns it, [[removeItem]]
 * takes one back out, and [[items]] reports them all.
 *
 * On macOS a toolbar is an `NSToolbar` attached with `window.toolbar`; its items
 * are served through the toolbar's delegate. The other toolkits carry a
 * window-level bar of tool buttons.
 */
trait UiToolbar extends UiDisposable:
  /** Stable identifier for this toolbar. */
  def id: Long

  /** The toolbar's items, in the order they were added. */
  def items: Seq[UiToolbarItem]

  /** Append an item named `title` to the toolbar and return it. */
  def addItem(title: String): UiToolbarItem

  /**
   * Remove an item from the toolbar. An item the toolbar does not hold — one
   * that was already removed, or that belongs to another toolbar — is left alone.
   */
  def removeItem(item: UiToolbarItem): Unit

  /** Whether the toolbar is currently shown. */
  def isVisible: Boolean

  /** Show or hide the toolbar. */
  def setVisible(visible: Boolean): Unit