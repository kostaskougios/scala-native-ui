package osui.ui

import osui.common.Rectangle
import osui.common.SelectionChangeEvent
import osui.common.Subscription
import osui.common.TreeNode
import osui.common.UiBrowser
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.SelectionCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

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
 * There is no typed value: [[text]] reports the selected node's label (empty
 * when nothing is selected), and writing it selects the first node whose label
 * matches, revealing its ancestors.
 *
 * The native layer routes the pick through the browser's real action target
 * and echoes the same native handle; this class fans that single native
 * callback out to every registered listener.
 */
final class Browser private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiBrowser with DisposableSupport:

  /** Listeners registered against this browser, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, SelectionChangeEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)
  private val subCounter = new AtomicLong(0L)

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

  // A browser has no field value of its own: `text` is the selected node's
  // label, and writing it is a programmatic selection of the first matching
  // node (silent, like every other programmatic write; ignored when nothing
  // matches).
  override def text: String = selectedNode.map(_.label).getOrElse("")
  override def text_=(s: String): Unit =
    val index = nodes.indexWhere(_.label == s)
    if index >= 0 then selectedIndex = index

  override def isEnabled: Boolean = bridge.nBrowserIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nBrowserSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nBrowserIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nBrowserSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nBrowserGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nBrowserSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def nodes: Seq[TreeNode] =
    val labels = bridge.nBrowserGetLabels(nativeHandle).toSeq
    val parents = bridge.nBrowserGetParents(nativeHandle).toSeq
    labels.zip(parents).map((label, parent) => TreeNode(label, parent))
  override def setNodes(nodes: Seq[TreeNode]): Unit =
    bridge.nBrowserSetNodes(
      nativeHandle, nodes.map(_.label).toArray, nodes.map(_.parent).toArray
    )

  override def selectedIndex: Int = bridge.nBrowserGetSelectedIndex(nativeHandle)
  override def selectedIndex_=(index: Int): Unit =
    bridge.nBrowserSetSelectedIndex(nativeHandle, index)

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
      if listeners.isEmpty then bridge.nBrowserSetSelectionChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new SelectionCallback:
      // The native layer reports only the new index; the routing key is this
      // widget, so events cannot cross between browsers.
      override def onSelectionChanged(selectedIndex: Int): Unit =
        val evt = SelectionChangeEvent(componentId, selectedIndex)
        listeners.forEach((_, l) => l(evt))
    bridge.nBrowserSetSelectionChangedCallback(nativeHandle, callback)

object Browser:
  /**
    * Create a browser inside `parent`, using the given frame.
    *
    * @param nodes the browser's nodes in flat order, each carrying its
    *              parent's flat index (`-1` for a root)
    */
  def create(
      nodes: Seq[TreeNode],
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): Browser =
    val bridge = Ui.nativeBridge
    val handle = bridge.nBrowserCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val browser = new Browser(handle, bridge, WidgetIds.next())
    browser.setNodes(nodes)
    browser

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 320, 200)