package osui.common

/**
 * A drop-down list — `NSComboBox` on macOS, a `CBS_DROPDOWN` /
 * `CBS_DROPDOWNLIST` combo box on Windows, a `GtkComboBox` on Linux.
 *
 * A combo box shows one item at a time and reveals the rest in a drop-down.
 * It may be *editable* (the user may type an arbitrary value into the field)
 * or read-only (the user may only pick from the list). Choosing an item from
 * the drop-down fires [[onSelectionChanged]].
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setItems]]) is silent: only a user-driven
 * selection reports an event.
 */
trait UiComboBox extends UiComponent:
  /** The items in the drop-down list, in order. */
  def items: Seq[String]
  def setItems(items: Seq[String]): Unit

  /**
   * Whether the user may type an arbitrary value into the field, or may only
   * pick from the list. A non-editable combo box always shows one of its items.
   */
  def isEditable: Boolean
  def setEditable(editable: Boolean): Unit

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
