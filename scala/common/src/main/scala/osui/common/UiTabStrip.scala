package osui.common

/**
 * A tab strip — an `NSTabView` on macOS, a `SysTabControl32` on Windows, a
 * `GtkNotebook` on Linux.
 *
 * A tab strip shows exactly one tab at a time: [[tabs]] are the tab labels, and
 * the user picks a tab, which fires [[onSelectionChanged]]. [[UiComponent.text]]
 * reports the selected tab's label (empty when there are no tabs), and writing
 * it selects the first matching tab.
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setTabs]] / [[UiComponent.text_=`]]) is silent:
 * only a user-driven pick reports an event. A tab strip always shows exactly one
 * tab, so replacing the list with [[setTabs]] selects the first tab (an empty
 * list selects nothing), and it cannot be deselected.
 */
trait UiTabStrip extends UiComponent:
  /** The tab labels, in order. */
  def tabs: Seq[String]
  def setTabs(tabs: Seq[String]): Unit

  /** Set the drag payload associated with each tab, by tab index. */
  def setDragPayloads(payloads: Seq[String]): Unit

  /** Vertical placement of each tab's label. */
  def verticalAlignment: VerticalAlignment
  def verticalAlignment_=(alignment: VerticalAlignment): Unit

  /** The index of the currently selected tab, or -1 when there are no tabs. */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The currently selected tab's label, if any. */
  def selectedTab: Option[String]

  /**
   * Register a listener fired when the user changes the selection, carrying the
   * index of the newly selected tab. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit
