package osui.ui

import osui.common.FocusComponent
import osui.common.FocusEvent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.FocusCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A focus component — a focusable view that reports keyboard focus gained and
 * lost. On macOS it is an `NSControl` subclass whose
 * `becomeFirstResponder` / `resignFirstResponder` overrides — the real AppKit
 * focus hooks — fire when the component takes or relinquishes first-responder
 * status.
 *
 * Lives in the OS-neutral `osui.ui` package: application code refers to
 * `osui.ui.Focus` no matter which platform module it is compiled against.
 *
 * The object holds an opaque native `handle` plus a Scala-level `componentId`;
 * the native layer routes events by *handle* and this class fans a single
 * native callback out to every registered listener. A focus component has no
 * text of its own — it is a focus target, not a display — so [[text]] is
 * always empty and writing it is ignored.
 *
 * Gain and loss are separate listeners because a component usually cares about
 * one of them. The native callback is installed once and detached when the
 * last listener of either kind is removed; a fresh registration reinstalls it.
 */
final class Focus private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiComponent with FocusComponent with DisposableSupport:

  /** Focus-gained listeners keyed by subscription handle. */
  private val gainedListeners = new ConcurrentHashMap[Long, FocusEvent => Unit]()
  /** Focus-lost listeners keyed by subscription handle. */
  private val lostListeners = new ConcurrentHashMap[Long, FocusEvent => Unit]()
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

  // A focus component has no text of its own: it is a focus target, not a
  // display.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nFocusIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nFocusSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nFocusIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nFocusSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nFocusGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nFocusSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  /**
   * Register a focus-gained listener. The native callback is installed once;
   * it dispatches to every registered listener for this component.
   */
  override def onFocusGained(listener: FocusEvent => Unit): Subscription =
    val sub = Subscription(Focus.nextSubscription)
    gainedListeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a focus-gained listener and detach from native when none remain. */
  override def offFocusGained(sub: Subscription): Unit =
    if sub != null then
      gainedListeners.remove(sub.handle)
      detachIfEmpty()

  /**
   * Register a focus-lost listener. The native callback is installed once; it
   * dispatches to every registered listener for this component.
   */
  override def onFocusLost(listener: FocusEvent => Unit): Subscription =
    val sub = Subscription(Focus.nextSubscription)
    lostListeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a focus-lost listener and detach from native when none remain. */
  override def offFocusLost(sub: Subscription): Unit =
    if sub != null then
      lostListeners.remove(sub.handle)
      detachIfEmpty()

  /** How many focus-gained listeners are currently attached. Primarily for tests. */
  def gainedListenerCount: Int = gainedListeners.size

  /** How many focus-lost listeners are currently attached. Primarily for tests. */
  def lostListenerCount: Int = lostListeners.size

  // Detach the native callback once no listener of either kind remains, so a
  // component with no listeners reports nothing. A fresh registration
  // reinstalls it (the install marker resets).
  private def detachIfEmpty(): Unit =
    if gainedListeners.isEmpty && lostListeners.isEmpty then
      bridge.nFocusSetFocusCallback(nativeHandle, null)
      installMarker.set(false)

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new FocusCallback:
      // The native layer reports the focus change on the AppKit main thread;
      // the routing key is this component, so events cannot cross between
      // components.
      override def onFocusGained(handle: Long): Unit =
        if handle == nativeHandle then
          val evt = FocusEvent(componentId, focused = true)
          gainedListeners.forEach((_, l) => l(evt))
      override def onFocusLost(handle: Long): Unit =
        if handle == nativeHandle then
          val evt = FocusEvent(componentId, focused = false)
          lostListeners.forEach((_, l) => l(evt))
    bridge.nFocusSetFocusCallback(nativeHandle, callback)

object Focus:
  private val subCounter = new AtomicLong(0L)
  private[osui] def nextSubscription: Long = subCounter.incrementAndGet()

  /** Create a focus component inside `parent`, using the given frame. */
  def create(parent: UiContainer, bounds: Rectangle = DefaultBounds): Focus =
    val bridge = Ui.nativeBridge
    val handle = bridge.nFocusCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Focus(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 200, 40)