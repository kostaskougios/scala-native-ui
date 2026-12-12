package osui.ui

import osui.common.Rectangle
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiProgressBar
import osui.common.WidgetIds
import osui.macos.JniBridge

/**
 * A progress bar — `NSProgressIndicator` on macOS, a `msctls_progress32`
 * control on Windows, a `GtkProgressBar` on Linux.
 *
 * A progress bar reports how far a task has got. It is display-only: it fires
 * no events, so there is nothing to register against. It is determinate (a
 * value within the range) or indeterminate (motion instead of a value);
 * setting [[setIndeterminate]] also starts the native indeterminate animation.
 *
 * There is no label of its own: [[text]] reports the value rendered as a
 * string, and writing it parses back and moves the bar (text that is not a
 * number is ignored).
 */
final class ProgressBar private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiProgressBar with DisposableSupport:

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

  // A progress bar has no label of its own: `text` is the value rendered as a
  // string, and writing it is a programmatic move of the bar (ignored when
  // the text is not a number).
  override def text: String = value.toString
  override def text_=(s: String): Unit =
    val parsed =
      try
        Some(java.lang.Double.parseDouble(s.trim))
      catch
        case _: NumberFormatException => None
    parsed.foreach(v => value = v)

  override def isEnabled: Boolean = bridge.nProgressBarIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nProgressBarSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nProgressBarIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nProgressBarSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nProgressBarGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nProgressBarSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def minValue: Double = bridge.nProgressBarGetMinValue(nativeHandle)
  override def minValue_=(v: Double): Unit =
    bridge.nProgressBarSetMinValue(nativeHandle, v)

  override def maxValue: Double = bridge.nProgressBarGetMaxValue(nativeHandle)
  override def maxValue_=(v: Double): Unit =
    bridge.nProgressBarSetMaxValue(nativeHandle, v)

  override def value: Double = bridge.nProgressBarGetValue(nativeHandle)
  override def value_=(v: Double): Unit =
    bridge.nProgressBarSetValue(nativeHandle, v)

  override def isIndeterminate: Boolean =
    bridge.nProgressBarIsIndeterminate(nativeHandle)
  override def setIndeterminate(indeterminate: Boolean): Unit =
    bridge.nProgressBarSetIndeterminate(nativeHandle, indeterminate)

object ProgressBar:
  /**
   * Create a progress bar inside `parent`, using the given frame. The bar
   * starts determinate; set [[UiProgressBar.minValue_=`]] /
   * [[UiProgressBar.maxValue_=`]] to widen its range, or
   * [[UiProgressBar.setIndeterminate]] for motion instead of a value.
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): ProgressBar =
    val bridge = Ui.nativeBridge
    val handle = bridge.nProgressBarCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new ProgressBar(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 20)