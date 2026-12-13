package osui.common

/**
 * A node of a [[UiTree]]. `parent` is the flat index of the node's parent —
 * its position in the tree's [[UiTree.nodes]] sequence — and `-1` marks a
 * root. The flat index is the node's own position in that sequence.
 *
 * `icon` is a system symbol name (e.g. "folder", "doc", "curlybraces") — the
 * icon the tree renders next to the label. An empty string means no icon.
 */
final case class TreeNode(label: String, parent: Int, icon: String = "")
