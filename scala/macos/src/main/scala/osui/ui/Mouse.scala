package osui.ui

import osui.common.DropEvent
import osui.common.MouseButton
import osui.common.MouseEvent
import osui.common.MouseComponent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.MouseCallback
import osui.macos.SurfaceDragEndCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A mouse component — a view that reports pointer gestures (press, release,
 * move, drag) and drops. On macOS it is an `NSControl` subclass whose
 * `mouseDown:` / `mouseUp:` / `mouseMoved:` / `mouseDragged:` overrides fire
 * when the pointer acts on it, and whose `performDragOperation:` reports a
 * drag-and-drop payload.
 *
 * Lives in the OS-neutral `osui.ui` package: application code refers to
 * `osui.ui.Mouse` no matter which platform module it is compiled against.
 *
 * The object holds an opaque native `handle` plus a Scala-level `componentId`;
 * the native layer routes events by *handle* and this class fans a single
 * native callback out to every registered listener. A mouse has no text of its
 * own — it is an input surface, not a display — so [[text]] is always empty
 * and writing it is ignored.
 *
 * Unlike a keyboard, a mouse needs no focus: the pointer acts on whichever
 * component is under it. The four gestures are separate listeners because a
 * listener usually cares about one of them (a click is a press, a double-click
 * is two presses, a drag is a press followed by moves). Each gesture carries a
 * [[MouseEvent]] with the location in the component's own coordinate space,
 * the button, the click count and the held modifiers; a drop carries a
 * [[DropEvent]] with the dropped payload's text.
 *
 * The native callback is installed once and detached when the last listener of
 * any kind is removed; a fresh registration reinstalls it.
 */
final class Mouse private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiComponent with MouseComponent with DisposableSupport:

  /** Press listeners keyed by subscription handle. */
  private val pressListeners = new ConcurrentHashMap[Long, MouseEvent => Unit]()
  /** Release listeners keyed by subscription handle. */
  private val releaseListeners = new ConcurrentHashMap[Long, MouseEvent => Unit]()
  /** Move listeners keyed by subscription handle. */
  private val moveListeners = new ConcurrentHashMap[Long, MouseEvent => Unit]()
  /** Drag listeners keyed by subscription handle. */
  private val dragListeners = new ConcurrentHashMap[Long, MouseEvent => Unit]()
  /** Drop listeners keyed by subscription handle. */
  private val dropListeners = new ConcurrentHashMap[Long, DropEvent => Unit]()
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

  // A mouse has no text of its own: it is an input surface, not a display.
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nMouseIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nMouseSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nMouseIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nMouseSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nMouseGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nMouseSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  /**
   * Register a press listener. The native callback is installed once; it
   * dispatches to every registered listener for this mouse.
   */
  override def onMousePress(listener: MouseEvent => Unit): Subscription =
    val sub = Subscription(Mouse.nextSubscription)
    pressListeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a press listener and detach from native when none remain. */
  override def offMousePress(sub: Subscription): Unit =
    if sub != null then
      pressListeners.remove(sub.handle)
      detachIfEmpty()

  /**
   * Register a release listener. The native callback is installed once; it
   * dispatches to every registered listener for this mouse.
   */
  override def onMouseRelease(listener: MouseEvent => Unit): Subscription =
    val sub = Subscription(Mouse.nextSubscription)
    releaseListeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a release listener and detach from native when none remain. */
  override def offMouseRelease(sub: Subscription): Unit =
    if sub != null then
      releaseListeners.remove(sub.handle)
      detachIfEmpty()

  /**
   * Register a move listener. The native callback is installed once; it
   * dispatches to every registered listener for this mouse.
   */
  override def onMouseMove(listener: MouseEvent => Unit): Subscription =
    val sub = Subscription(Mouse.nextSubscription)
    moveListeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a move listener and detach from native when none remain. */
  override def offMouseMove(sub: Subscription): Unit =
    if sub != null then
      moveListeners.remove(sub.handle)
      detachIfEmpty()

  /**
   * Register a drag listener. The native callback is installed once; it
   * dispatches to every registered listener for this mouse.
   */
  override def onMouseDrag(listener: MouseEvent => Unit): Subscription =
    val sub = Subscription(Mouse.nextSubscription)
    dragListeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a drag listener and detach from native when none remain. */
  override def offMouseDrag(sub: Subscription): Unit =
    if sub != null then
      dragListeners.remove(sub.handle)
      detachIfEmpty()

  /**
   * Register a drag-and-drop listener. The native callback is installed once;
   * it dispatches to every registered listener for this mouse.
   */
  override def onDragDrop(listener: DropEvent => Unit): Subscription =
    val sub = Subscription(Mouse.nextSubscription)
    dropListeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a drag-and-drop listener and detach from native when none remain. */
  override def offDragDrop(sub: Subscription): Unit =
    if sub != null then
      dropListeners.remove(sub.handle)
      detachIfEmpty()

  // --- drag payload --------------------------------------------------------
  // The payload a drag started on this mouse carries — what a drag session
  // writes onto the drag pasteboard. An empty payload (the default) means
  // drags are not sessions: mouseDragged: only reports the gesture. Setting a
  // payload makes a real drag event begin a drag session carrying it; the
  // session is gated on the event's window number, so the simulate helpers —
  // which synthesise events with window number 0 — never start one.
  /** Set the payload a drag started on this mouse carries; empty clears it. */
  def setDragPayload(payload: String): Unit =
    bridge.nMouseSetDragPayload(nativeHandle, payload)

  /** The payload a drag started on this mouse carries; empty when it carries none. */
  def dragPayload: String = bridge.nMouseGetDragPayload(nativeHandle)

  /** Register a handler for this drag source ending outside an IDE window. */
  def onDragEndedOutside(listener: String => Unit): Unit =
    bridge.nSurfaceDragEndSetCallback(nativeHandle, new SurfaceDragEndCallback:
      override def onDragEnded(handle: Long, payload: String): Unit =
        if handle == nativeHandle then listener(payload)
    )

  // Detach the native callback once no listener of any kind remains, so a
  // mouse with no listeners reports nothing. A fresh registration reinstalls
  // it (the install marker resets).
  private def detachIfEmpty(): Unit =
    if pressListeners.isEmpty && releaseListeners.isEmpty &&
      moveListeners.isEmpty && dragListeners.isEmpty && dropListeners.isEmpty
    then
      bridge.nMouseSetMouseCallback(nativeHandle, null)
      installMarker.set(false)

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new MouseCallback:
      // The native layer reports the gesture on the AppKit main thread; the
      // routing key is this mouse, so events cannot cross between mice.
      override def onMousePress(
          handle: Long, x: Double, y: Double, button: Int,
          clickCount: Int, modifiers: Int
      ): Unit =
        if handle == nativeHandle then
          val evt =
            MouseEvent(componentId, x, y, MouseButton.fromJni(button), clickCount, modifiers)
          pressListeners.forEach((_, l) => l(evt))
      override def onMouseRelease(
          handle: Long, x: Double, y: Double, button: Int,
          clickCount: Int, modifiers: Int
      ): Unit =
        if handle == nativeHandle then
          val evt =
            MouseEvent(componentId, x, y, MouseButton.fromJni(button), clickCount, modifiers)
          releaseListeners.forEach((_, l) => l(evt))
      override def onMouseMove(
          handle: Long, x: Double, y: Double, button: Int,
          clickCount: Int, modifiers: Int
      ): Unit =
        if handle == nativeHandle then
          val evt =
            MouseEvent(componentId, x, y, MouseButton.fromJni(button), clickCount, modifiers)
          moveListeners.forEach((_, l) => l(evt))
      override def onMouseDrag(
          handle: Long, x: Double, y: Double, button: Int,
          clickCount: Int, modifiers: Int
      ): Unit =
        if handle == nativeHandle then
          val evt =
            MouseEvent(componentId, x, y, MouseButton.fromJni(button), clickCount, modifiers)
          dragListeners.forEach((_, l) => l(evt))
      override def onDrop(handle: Long, data: String): Unit =
        if handle == nativeHandle then
          val evt = DropEvent(componentId, data)
          dropListeners.forEach((_, l) => l(evt))
    bridge.nMouseSetMouseCallback(nativeHandle, callback)

object Mouse:
  private val subCounter = new AtomicLong(0L)
  private[osui] def nextSubscription: Long = subCounter.incrementAndGet()

  /** Create a mouse component inside `parent`, using the given frame. */
  def create(parent: UiContainer, bounds: Rectangle = DefaultBounds): Mouse =
    val bridge = Ui.nativeBridge
    val handle = bridge.nMouseCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new Mouse(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 200, 120)