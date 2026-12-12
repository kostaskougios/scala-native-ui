package osui.ui

import osui.common.Alignment
import osui.common.Rectangle
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiLabel
import osui.common.WidgetIds
import osui.macos.JniBridge

/**
 * Static, non-interactive text — `NSTextField` in label style on macOS, a
 * `STATIC` control on Windows, `GtkLabel` on Linux.
 *
 * Labels have no events of their own; they are updated from other widgets'
 * event handlers (see `osui.examples.LabelExample`).
 */
final class Label private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiLabel with DisposableSupport:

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

  override def text: String = bridge.nLabelGetText(nativeHandle)
  override def text_=(s: String): Unit = bridge.nLabelSetText(nativeHandle, s)

  override def isEnabled: Boolean = bridge.nLabelIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nLabelSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nLabelIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nLabelSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nLabelGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nLabelSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def alignment: Alignment =
    Alignment.fromJni(bridge.nLabelGetAlignment(nativeHandle))
  override def alignment_=(a: Alignment): Unit =
    bridge.nLabelSetAlignment(nativeHandle, a.jniValue)

  override def maxLines: Int = bridge.nLabelGetMaxLines(nativeHandle)
  override def maxLines_=(n: Int): Unit = bridge.nLabelSetMaxLines(nativeHandle, n)

object Label:
  /** Create a label inside `parent`, using the given frame. */
  def create(
      text: String,
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds,
      alignment: Alignment = Alignment.Start
  ): Label =
    val bridge = Ui.nativeBridge
    val handle = bridge.nLabelCreate(
      parent.nativeHandle,
      text,
      bounds.x,
      bounds.y,
      bounds.width,
      bounds.height,
      alignment.jniValue
    )
    new Label(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 260, 24)