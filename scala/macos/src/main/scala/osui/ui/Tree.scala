package osui.ui

import osui.common.Rectangle
import osui.common.SelectionChangeEvent
import osui.common.ItemActivatedEvent
import osui.common.Subscription
import osui.common.TreeNode
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiTree
import osui.common.VerticalAlignment
import osui.common.WidgetIds
import osui.macos.ActivationCallback
import osui.macos.JniBridge
import osui.macos.SelectionCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A tree view — a hierarchical `NSOutlineView` on macOS, a `SysTreeView32` on
 * Windows, a `GtkTreeView` on Linux.
 *
 * A tree is the table's foundation given a hierarchy: [[nodes]] is a flat
 * sequence in which each node carries its [[TreeNode.label]] and the flat index
 * of its [[TreeNode.parent]] (`-1` for a root), and the native widget renders
 * it as a hierarchy with disclosure triangles. The user expands and collapses
 * branches and picks a node, and the pick fires [[onSelectionChanged]]. A node
 * nested inside a collapsed branch is not a visible row, so it cannot be picked
 * until its branch is expanded.
 *
 * There is no typed value: [[text]] reports the selected node's label (empty
 * when nothing is selected), and writing it selects the first node whose label
 * matches.
 *
 * The native layer routes the pick through the tree's real delegate and echoes
 * the same native handle; this class fans that single native callback out to
 * every registered listener.
 */
final class Tree private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiTree with DisposableSupport:

  /** Listeners registered against this tree, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, SelectionChangeEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)
  private val subCounter = new AtomicLong(0L)

  /** Activation listeners, keyed by subscription handle — a separate table
    * because activation is its own event, not a selection change. */
  private val activationListeners =
    new ConcurrentHashMap[Long, ItemActivatedEvent => Unit]()
  private val activationInstallMarker = new AtomicBoolean(false)

  override def id: Long = componentId
  override def accessibilityLabel: String = bridge.nAccessibilityGetLabel(nativeHandle)
  override def accessibilityLabel_=(s: String): Unit = bridge.nAccessibilitySetLabel(nativeHandle, s)
  override def accessibilityRole: String = bridge.nAccessibilityGetRole(nativeHandle)
  override def accessibilityRole_=(s: String): Unit = bridge.nAccessibilitySetRole(nativeHandle, s)

  // --- context menu ---------------------------------------------------------
  // The right-click hook: the attached menu's stored reference plus the one JNI
  // call that installs it on the widget's view. Writing None detaches it.
  @volatile private var contextMenuRef: Option[UiContextMenu] = None
  override def contextMenu: Option[UiContextMenu] = contextMenuRef
  override def contextMenu_=(menu: Option[UiContextMenu]): Unit =
    contextMenuRef = menu
    bridge.nContextMenuAttach(nativeHandle, menu.map(_.nativeHandle).getOrElse(0L))

  // A tree has no field value of its own: `text` is the selected node's label,
  // and writing it is a programmatic selection of the first matching node
  // (silent, like every other programmatic write; ignored when nothing
  // matches).
  override def text: String = selectedNode.map(_.label).getOrElse("")
  override def text_=(s: String): Unit =
    val index = nodes.indexWhere(_.label == s)
    if index >= 0 then selectedIndex = index

  override def isEnabled: Boolean = bridge.nTreeIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nTreeSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nTreeIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nTreeSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nTreeGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nTreeSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def nodes: Seq[TreeNode] =
    val labels = bridge.nTreeGetLabels(nativeHandle).toSeq
    val parents = bridge.nTreeGetParents(nativeHandle).toSeq
    val icons = bridge.nTreeGetIcons(nativeHandle).toSeq
    labels.zip(parents).zip(icons).map: element =>
      val ((label, parent), icon) = element
      TreeNode(label, parent, icon)
  override def setNodes(nodes: Seq[TreeNode]): Unit =
    bridge.nTreeSetNodes(
      nativeHandle, nodes.map(_.label).toArray, nodes.map(_.parent).toArray,
      nodes.map(_.icon).toArray
    )

  override def verticalAlignment: VerticalAlignment =
    VerticalAlignment.fromJni(bridge.nTreeGetVerticalAlignment(nativeHandle))
  override def verticalAlignment_=(alignment: VerticalAlignment): Unit =
    bridge.nTreeSetVerticalAlignment(nativeHandle, alignment.jniValue)

  override def isExpanded(index: Int): Boolean =
    bridge.nTreeIsExpanded(nativeHandle, index)
  override def setExpanded(index: Int, expanded: Boolean): Unit =
    bridge.nTreeSetExpanded(nativeHandle, index, expanded)

  override def selectedIndex: Int = bridge.nTreeGetSelectedIndex(nativeHandle)
  override def selectedIndex_=(index: Int): Unit =
    bridge.nTreeSetSelectedIndex(nativeHandle, index)

  override def selectedNode: Option[TreeNode] =
    val index = selectedIndex
    if index >= 0 then Some(nodes.apply(index)) else None

  /** Register a selection listener; installs the native callback once. */
  override def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offSelectionChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nTreeSetSelectionChangedCallback(nativeHandle, null)

  /**
    * Register an activation listener (a double-click on a node); installs the
    * native callback once. The event carries the activated node's index — the
    * same index the selection events report.
    */
  override def onItemActivated(listener: ItemActivatedEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    activationListeners.put(sub.handle, listener)
    ensureNativeActivationListenerInstalled()
    sub

  /** Remove an activation listener and detach from native when none remain. */
  override def offItemActivated(sub: Subscription): Unit =
    if sub != null then
      activationListeners.remove(sub.handle)
      if activationListeners.isEmpty then bridge.nTreeSetActivatedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new SelectionCallback:
      // The native layer reports only the new index; the routing key is this
      // widget, so events cannot cross between trees.
      override def onSelectionChanged(selectedIndex: Int): Unit =
        val evt = SelectionChangeEvent(componentId, selectedIndex)
        listeners.forEach((_, l) => l(evt))
    bridge.nTreeSetSelectionChangedCallback(nativeHandle, callback)

  private def ensureNativeActivationListenerInstalled(): Unit =
    if activationInstallMarker.get() then return
    activationInstallMarker.set(true)
    val callback = new ActivationCallback:
      // The native layer reports only the activated index; the routing key is
      // this widget, so events cannot cross between trees.
      override def onItemActivated(index: Int): Unit =
        val evt = ItemActivatedEvent(componentId, index)
        activationListeners.forEach((_, l) => l(evt))
    bridge.nTreeSetActivatedCallback(nativeHandle, callback)

object Tree:
  /**
    * Create a tree inside `parent`, using the given frame.
    *
    * @param nodes the tree's nodes in flat order, each carrying its parent's
    *              flat index (`-1` for a root)
    */
  def create(
      nodes: Seq[TreeNode],
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): Tree =
    val bridge = Ui.nativeBridge
    val handle = bridge.nTreeCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val tree = new Tree(handle, bridge, WidgetIds.next())
    tree.setNodes(nodes)
    tree

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 260, 200)