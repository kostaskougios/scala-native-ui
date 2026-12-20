package osui.ui

import osui.common.Rectangle
import osui.common.Rgb
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiPanel
import osui.common.WidgetIds
import osui.macos.JniBridge

import scala.collection.mutable.ArrayBuffer

/**
 * A panel — a plain container: an `NSBox` on macOS, a container panel on
 * Windows, a `GtkBox`/`GtkFrame` on Linux.
 *
 * A panel is the generic container: it is itself placed inside a window (or
 * another container) and holds child widgets, which are parented into it the
 * same way they are parented into a [[Window]]. It fires no events of its own
 * — it is the surface other widgets are laid out on.
 *
 * A panel carries no label of its own, so [[text]] is always the empty string
 * and writing it does nothing; the titled sibling is [[GroupBox]].
 */
class Panel private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiPanel with DisposableSupport:

  /** The panel's children, in creation order. */
  private val kids = ArrayBuffer.empty[UiComponent]

  // Disposal cascades down the tree: every child is disposed first, then the
  // container's own native object — releasing the parent first would leave
  // the children's views pointing at a released superview.
  override def dispose(): Unit =
    kids.synchronized(kids.foreach(_.dispose()))
    super.dispose()

  override def id: Long = componentId
  /** Set the surface fill used by the panel container. */
  def backgroundColor_=(color: Rgb): Unit =
    bridge.nPanelSetBackground(nativeHandle, color.red, color.green, color.blue, color.alpha)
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

  override def add(child: UiComponent): Unit = kids.synchronized:
    kids += child
  override def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then kids.remove(idx)

  // A panel carries no label of its own.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nPanelIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nPanelSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nPanelIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nPanelSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nPanelGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nPanelSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

object Panel:
  /**
   * Create a panel inside `parent`, using the given frame.
   *
   * @param parent the container the panel is placed into — a window or another
   *               panel / group box
   */
  def create(parent: UiContainer, bounds: Rectangle = DefaultBounds): Panel =
    val bridge = Ui.nativeBridge
    val handle = bridge.nPanelCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Panel(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 160)
