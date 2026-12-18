package osui.common

/**
 * A tree view — a hierarchical `NSOutlineView` on macOS, a `SysTreeView32` on
 * Windows, a `GtkTreeView` on Linux.
 *
 * A tree is the table's foundation given a hierarchy: [[nodes]] is a flat
 * sequence in which each node carries its [[TreeNode.label]] and the flat
 * index of its [[TreeNode.parent]] (`-1` for a root), and the native widget
 * renders it as a hierarchy with disclosure triangles. The user expands and
 * collapses branches and picks a node, and the pick fires
 * [[onSelectionChanged]]; a double-click on a node fires [[onItemActivated]].
 * A node nested inside a collapsed branch is not a
 * visible row, so it cannot be picked until its branch is expanded.
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setNodes]] / [[setExpanded]] / [[UiComponent.text_=`]])
 * is silent: only a user-driven pick reports an event. Replacing the tree with
 * [[setNodes]] collapses every node and clears the selection.
 * [[UiComponent.text]] reports the selected node's label (empty when nothing
 * is selected), and writing it selects the first node whose label matches.
 */
trait UiTree extends UiComponent:
  /** The tree's nodes in flat order; each carries its parent's flat index. */
  def nodes: Seq[TreeNode]
  def setNodes(nodes: Seq[TreeNode]): Unit

  /** Vertical placement of each node's label within its row. */
  def verticalAlignment: VerticalAlignment
  def verticalAlignment_=(alignment: VerticalAlignment): Unit

  /**
   * Whether the node at `index` is expanded (its children are visible). An
   * out-of-range index is not expanded. Writing it expands or collapses the
   * node silently — expansion is not a user gesture the tree reports.
   */
  def isExpanded(index: Int): Boolean
  def setExpanded(index: Int, expanded: Boolean): Unit

  /** The index of the currently selected node, or -1 when none is selected. */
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

  /**
    * Register a listener fired when the user activates a node — a double-click
    * on it, carrying the node's index. Activation is its own gesture: a
    * double-click also selects the node, so a selection event fires alongside.
    * Returns a de-registration token.
    */
  def onItemActivated(listener: ItemActivatedEvent => Unit): Subscription

  /** Remove a previously registered activation listener. */
  def offItemActivated(sub: Subscription): Unit
