package osui.ui

import osui.common.Rectangle
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiStack
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * A stack / card layout — an `NSStackView` on macOS, a card panel on Windows,
 * a `GtkStack` on Linux.
 *
 * A stack is a container that shows exactly one of its children — a *card* — at
 * a time. Every child added to the stack is a card; [[selectedIndex]] picks
 * which one is shown and the others are hidden. A card is parented into the
 * stack with [[add]], which adopts it natively however it was created, so a
 * card's bounds are relative to the stack.
 *
 * A stack carries no label of its own, so [[text]] is always the empty string
 * and writing it does nothing. It fires no events of its own — switching a card
 * is a layout action, not a user gesture the stack reports — and a programmatic
 * write ([[selectedIndex_=`]]) is silent. An out-of-range index is ignored, and
 * a freshly created stack shows no card until one is selected.
 */
final class Stack private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiStack with DisposableSupport:

  /** The stack's cards, in creation order. */
  private val kids = ArrayBuffer.empty[UiComponent]

  // Disposal cascades down the tree: every child is disposed first, then the
  // container's own native object — releasing the parent first would leave
  // the children's views pointing at a released superview.
  override def dispose(): Unit =
    kids.synchronized(kids.foreach(_.dispose()))
    super.dispose()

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
  override def children: Seq[UiComponent] = kids.synchronized(kids.toSeq)

  /** Adopt `child` as a card: parent it into the stack, hidden until shown. */
  override def add(child: UiComponent): Unit = kids.synchronized:
    if !kids.contains(child) then
      bridge.nStackAddCard(nativeHandle, child.nativeHandle)
      kids += child

  /** Detach `child` from the stack, re-syncing the shown index natively. */
  override def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then
      bridge.nStackRemoveCard(nativeHandle, child.nativeHandle)
      kids.remove(idx)

  // A stack carries no label of its own.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nStackIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nStackSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nStackIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nStackSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nStackGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nStackSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def selectedIndex: Int = bridge.nStackGetSelectedIndex(nativeHandle)
  override def selectedIndex_=(index: Int): Unit =
    bridge.nStackSetSelectedIndex(nativeHandle, index)

object Stack:
  /**
   * Create a stack inside `parent`, using the given frame.
   *
   * @param parent the container the stack is placed into — a window or another
   *               panel / group box / stack
   */
  def create(parent: UiContainer, bounds: Rectangle = DefaultBounds): Stack =
    val bridge = Ui.nativeBridge
    val handle = bridge.nStackCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Stack(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 160)