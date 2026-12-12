package osui.ui

import osui.common.ActionEvent
import osui.common.ActionComponent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.ActionCallback
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A push button — `NSButton` on macOS, `BS_TEXT`/`BS_PUSHBUTTON` on Windows,
 * `GtkButton` on Linux.
 *
 * Lives in the OS-neutral `osui.ui` package: application code refers to
 * `osui.ui.Button` no matter which platform module it is compiled against.
 *
 * The object holds an opaque native `handle` plus a Scala-level `componentId`;
 * the native layer routes events by *handle* and this class fans a single
 * native callback out to every registered listener.
 */
final class Button private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiComponent with ActionComponent with DisposableSupport:

  /** Listeners registered against this button, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, ActionEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)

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

  override def text: String = bridge.nButtonGetTitle(nativeHandle)
  override def text_=(s: String): Unit = bridge.nButtonSetTitle(nativeHandle, s)

  override def isEnabled: Boolean = bridge.nButtonIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nButtonSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nButtonIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nButtonSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nButtonGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nButtonSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  /**
   * Register an action listener. The native callback is installed once; it
   * dispatches to every registered listener for this button.
   */
  override def onAction(listener: ActionEvent => Unit): Subscription =
    val sub = Subscription(Button.nextSubscription)
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a previously registered listener and detach from native when empty. */
  override def offAction(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nSetActionCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new ActionCallback:
      override def onClick(handle: Long): Unit =
        if handle == nativeHandle then
          val evt = ActionEvent(componentId, text)
          listeners.forEach((_, l) => l(evt))
    bridge.nSetActionCallback(nativeHandle, callback)

object Button:
  private val subCounter = new AtomicLong(0L)
  private[osui] def nextSubscription: Long = subCounter.incrementAndGet()

  /** Create a button inside `parent`, using the given frame. */
  def create(title: String, parent: UiContainer, bounds: Rectangle = DefaultBounds): Button =
    val bridge = Ui.nativeBridge
    val handle = bridge.nButtonCreate(
      parent.nativeHandle, title, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Button(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 140, 40)