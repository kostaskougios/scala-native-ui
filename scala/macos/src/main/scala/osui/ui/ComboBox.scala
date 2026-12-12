package osui.ui

import osui.common.Rectangle
import osui.common.SelectionChangeEvent
import osui.common.Subscription
import osui.common.UiComboBox
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.SelectionCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A drop-down list — `NSComboBox` on macOS, a `CBS_DROPDOWN` /
 * `CBS_DROPDOWNLIST` combo box on Windows, a `GtkComboBox` on Linux.
 *
 * Lives in the OS-neutral `osui.ui` package: application code refers to
 * `osui.ui.ComboBox` no matter which platform module it is compiled against.
 *
 * The native layer tracks the selected index (AppKit's `NSComboBox` exposes no
 * `selectedIndex` accessor of its own) and fires a selection event through the
 * native delegate when the user picks an item; this class fans that single
 * native callback out to every registered listener.
 */
final class ComboBox private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiComboBox with DisposableSupport:

  /** Listeners registered against this combo box, keyed by subscription handle. */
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

  override def text: String = bridge.nComboBoxGetText(nativeHandle)
  override def text_=(s: String): Unit = bridge.nComboBoxSetText(nativeHandle, s)

  override def isEnabled: Boolean = bridge.nComboBoxIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nComboBoxSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nComboBoxIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nComboBoxSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nComboBoxGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nComboBoxSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def items: Seq[String] = bridge.nComboBoxGetItems(nativeHandle).toSeq
  override def setItems(items: Seq[String]): Unit =
    bridge.nComboBoxSetItems(nativeHandle, items.toArray)

  override def isEditable: Boolean = bridge.nComboBoxIsEditable(nativeHandle)
  override def setEditable(editable: Boolean): Unit =
    bridge.nComboBoxSetEditable(nativeHandle, editable)

  override def selectedIndex: Int = bridge.nComboBoxGetSelectedIndex(nativeHandle)
  override def selectedIndex_=(index: Int): Unit =
    bridge.nComboBoxSetSelectedIndex(nativeHandle, index)

  override def selectedItem: Option[String] =
    val index = selectedIndex
    if index >= 0 then Some(items.apply(index)) else None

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
      if listeners.isEmpty then bridge.nComboBoxSetSelectionChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new SelectionCallback:
      // The native layer reports only the new index; the routing key is this
      // widget, so events cannot cross between combo boxes.
      override def onSelectionChanged(selectedIndex: Int): Unit =
        val evt = SelectionChangeEvent(componentId, selectedIndex)
        listeners.forEach((_, l) => l(evt))
    bridge.nComboBoxSetSelectionChangedCallback(nativeHandle, callback)

object ComboBox:
  /**
   * Create a combo box inside `parent`, using the given frame.
   *
   * @param items    the drop-down list's entries
   * @param editable whether the user may type an arbitrary value; defaults to
   *                 a read-only drop-down that only accepts list picks
   */
  def create(
      items: Seq[String],
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds,
      editable: Boolean = false
  ): ComboBox =
    val bridge = Ui.nativeBridge
    val handle = bridge.nComboBoxCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val combo = new ComboBox(handle, bridge, WidgetIds.next())
    combo.setItems(items)
    // NSComboBox defaults to editable, so set it explicitly either way: this
    // keeps the read-only drop-down the default and makes the flag round-trip.
    combo.setEditable(editable)
    combo

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 28)