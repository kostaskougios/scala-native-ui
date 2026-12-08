package osui.ui

import osui.common.Rectangle
import osui.common.UiContainer
import osui.common.UiGroupBox
import osui.common.WidgetIds
import osui.macos.JniBridge

/**
 * A group box — a [[Panel]] whose border carries a [[title]]: an `NSBox` with a
 * title on macOS, a `BS_GROUPBOX` control on Windows, a `GtkFrame` with a label
 * on Linux.
 *
 * A group box is a panel in all but appearance: the same children, the same
 * parenting, the same enabled/visibility/bounds. Its only addition is the
 * [[title]] drawn on its border, which labels the group; [[text]] is that same
 * title, so the two always agree.
 */
final class GroupBox private[osui] (
    nativeHandle: Long,
    bridge: JniBridge,
    componentId: Long
) extends Panel(nativeHandle, bridge, componentId) with UiGroupBox:

  override def title: String = bridge.nGroupBoxGetTitle(nativeHandle)
  override def title_=(s: String): Unit = bridge.nGroupBoxSetTitle(nativeHandle, s)

  // A group box's "text" *is* its title, so the two always agree.
  override def text: String = title
  override def text_=(s: String): Unit = title = s

object GroupBox:
  /**
   * Create a group box inside `parent`, using the given frame.
   *
   * @param parent the container the group box is placed into — a window or
   *               another panel / group box
   * @param title  the title drawn on the group box's border
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds,
      title: String = ""
  ): GroupBox =
    val bridge = Ui.nativeBridge
    val handle = bridge.nGroupBoxCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val box = new GroupBox(handle, bridge, WidgetIds.next())
    if title.nonEmpty then box.title = title
    box

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 160)