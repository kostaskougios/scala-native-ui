package osui.common

/**
 * An outline / expandable list — a columnar `NSBrowser` on macOS.
 *
 * The browser is the tree's flat node model rendered a different way: the same
 * [[TreeNode]] sequence drives it, but the hierarchy is shown as COLUMNS
 * instead of an indented tree. Selecting a node reveals its children in the
 * next column (Finder's column view), so the "expand" of a branch is the pick
 * itself and there is no separate expand/collapse state. The pick fires
 * [[onSelectionChanged]].
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setNodes]] / [[UiComponent.text_=`]]) is silent:
 * only a user-driven pick reports an event. Replacing the hierarchy with
 * [[setNodes]] reloads the browser and clears the selection. [[UiComponent.text]]
 * reports the selected node's label (empty when nothing is selected), and
 * writing it selects the first node whose label matches, revealing its
 * ancestors.
 */
trait UiBrowser extends UiComponent:
  /** The browser's nodes in flat order; each carries its parent's flat index. */
  def nodes: Seq[TreeNode]
  def setNodes(nodes: Seq[TreeNode]): Unit

  /**
   * The index of the currently selected node — the deepest selection — or -1
   * when none is selected. Writing it selects the node, revealing its
   * ancestors; an out-of-range index is ignored.
   */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The currently selected node, if any. */
  def selectedNode: Option[TreeNode]

  /**
   * Register a listener fired when the user changes the selection, carrying
   * the index of the newly selected node. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit
