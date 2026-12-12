package osui.common

/**
 * A single item in a menu's dropdown — a plain line of text that, when the user
 * activates it, fires an [[ActionEvent]].
 *
 * Like the menu and menu bar it belongs to, a menu item is headless: it has no
 * geometry and no parent of its own — it is a line in a dropdown, not a widget
 * in a window. Its title is the label the dropdown shows for it, and writing the
 * title renames it.
 */
trait UiMenuItem extends UiDisposable:
  /** Stable identifier for this menu item. */
  def id: Long

  /** The item's title — the label the dropdown shows for it. */
  def title: String
  def title_=(s: String): Unit

  /**
   * Register a listener fired when the user activates the item. Returns a
   * de-registration token.
   */
  def onAction(listener: ActionEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offAction(sub: Subscription): Unit
