package osui.common

/**
 * A single item in a toolbar — a bordered, clickable button that, when the user
 * activates it, fires an [[ActionEvent]].
 *
 * Like the [[UiToolbar]] it belongs to, an item is carried by the window rather
 * than parented into a view: it is a button in the toolbar, not a widget in a
 * view. Its title is the label the toolbar shows for it, and writing the title
 * renames it.
 */
trait UiToolbarItem extends UiDisposable:
  /** Stable identifier for this item. */
  def id: Long

  /** The item's title — the label the toolbar shows for it. */
  def title: String
  def title_=(s: String): Unit

  /**
   * Register a listener fired when the user activates the item. Returns a
   * de-registration token.
   */
  def onAction(listener: ActionEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offAction(sub: Subscription): Unit