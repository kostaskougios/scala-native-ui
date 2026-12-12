package osui.common

/**
 * A list box — `NSTableView` (single column) on macOS, a `LBS_STANDARD`
 * `ListBox` on Windows, a `GtkTreeView` on Linux.
 *
 * Unlike [[UiComboBox]] the whole list is always visible: the user scrolls to
 * an item and picks it, and the pick fires [[onSelectionChanged]]. There is no
 * typed value — [[UiComponent.text]] reports the selected item (empty when
 * nothing is selected), and writing it selects the first matching item.
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setItems]] / [[UiComponent.text_=`]]) is silent:
 * only a user-driven selection reports an event. Replacing the list with
 * [[setItems]] clears the selection.
 */
trait UiListBox extends UiComponent:
  /** The items in the list, in order. */
  def items: Seq[String]
  def setItems(items: Seq[String]): Unit

  /** The index of the currently selected item, or -1 when none is selected. */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The currently selected item, if any. */
  def selectedItem: Option[String]

  /**
   * Register a listener fired when the user changes the selection, carrying
   * the index of the newly selected item. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit
