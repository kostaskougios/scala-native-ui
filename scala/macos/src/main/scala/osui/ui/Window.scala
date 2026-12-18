package osui.ui

import osui.common.Point
import osui.common.Rectangle
import osui.common.Appearance
import osui.common.Subscription
import osui.common.UiComponent
import osui.common.UiContextMenu
import osui.common.UiScreen
import osui.common.UiWindow
import osui.macos.JniBridge
import osui.macos.WindowCloseCallback
import osui.macos.WindowDropCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Top-level window — `NSWindow` on macOS, a registered window class on
 * Windows, a `GtkWindow` on Linux.
 *
 * Lives in the OS-neutral `osui.ui` package so application code does not have
 * to know which platform it is compiled against.
 */
final class Window private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge
) extends UiWindow with DisposableSupport:

  private val kids = scala.collection.mutable.ArrayBuffer.empty[UiComponent]

  // Disposal cascades down the tree: every child is disposed first, then the
  // container's own native object — releasing the parent first would leave
  // the children's views pointing at a released superview.
  override def dispose(): Unit =
    Window.untrack(this)
    kids.synchronized(kids.foreach(_.dispose()))
    super.dispose()

  /** Close listeners keyed by subscription handle. */
  private val closeListeners = new ConcurrentHashMap[Long, () => Unit]()
  private val closeFired = new AtomicBoolean(false)
  private val closedSignal = new CountDownLatch(1)
  private val subCounter = new AtomicLong(0L)

  override def id: Long = nativeHandle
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

  override def title: String = bridge.nWindowTitle(nativeHandle)
  override def title_=(s: String): Unit = bridge.nWindowSetTitle(nativeHandle, s)

  override def add(child: UiComponent): Unit = kids.synchronized:
    kids += child
  override def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then kids.remove(idx)

  // A window's "text" *is* its title. A window is not enabled or disabled as a
  // whole — that question belongs to the controls inside it.
  override def text: String = title
  override def text_=(s: String): Unit = title = s
  override def isEnabled: Boolean = true
  override def setEnabled(enabled: Boolean): Unit = ()

  // --- geometry ---------------------------------------------------------
  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nWindowGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nWindowSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  // The screen the window is on: the native layer resolves the window's
  // screen to its index in the toolkit's enumeration, and the screen's
  // properties are read by that index (None when there is no screen).
  override def screen: Option[UiScreen] =
    Screens.at(bridge.nWindowScreenIndex(nativeHandle))

  // --- visibility -------------------------------------------------------
  /** Whether the window is currently on screen. */
  override def isVisible: Boolean = bridge.nWindowIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    if visible then show() else hide()

  /** Show the window, centred and made key/frontmost. */
  override def open(): Unit =
    bridge.nWindowOpen(nativeHandle)
    installCloseListenerIfNeeded()

  /** Order the window front without making it key. */
  override def show(): Unit = bridge.nWindowShow(nativeHandle)

  /** Hide the window without destroying it; [[show]] brings it back. */
  override def hide(): Unit = bridge.nWindowHide(nativeHandle)

  /** Close the window, notifying any registered close listeners. */
  override def close(): Unit =
    bridge.nWindowClose(nativeHandle)
    notifyClosed()

  // --- minimise / maximise ---------------------------------------------
  override def minimize(): Unit = bridge.nWindowMinimize(nativeHandle)
  override def deminimize(): Unit = bridge.nWindowDeminiaturize(nativeHandle)
  override def isMinimized: Boolean = bridge.nWindowIsMinimized(nativeHandle)

  /** Toggle maximised state, as the window's zoom button would. */
  override def maximize(): Unit = bridge.nWindowMaximize(nativeHandle)
  override def isMaximized: Boolean = bridge.nWindowIsMaximized(nativeHandle)

  // --- z-order ----------------------------------------------------------
  override def raise(): Unit = bridge.nWindowRaise(nativeHandle)
  override def lower(): Unit = bridge.nWindowLower(nativeHandle)

  // --- activation / focus ----------------------------------------------
  override def activate(): Unit =
    bridge.nWindowActivate(nativeHandle)
    installCloseListenerIfNeeded()
  override def isActive: Boolean = bridge.nWindowIsActive(nativeHandle)
  override def isFocusable: Boolean = bridge.nWindowIsFocusable(nativeHandle)
  override def setFocusable(focusable: Boolean): Unit =
    bridge.nWindowSetFocusable(nativeHandle, focusable)

  // --- appearance ---------------------------------------------------------
  // The window's visual appearance: the forced one, or the OS appearance it
  // resolves to when it follows the system.
  override def appearance: Appearance =
    Appearance.fromJni(bridge.nWindowGetAppearance(nativeHandle))
  override def appearance_=(a: Appearance): Unit =
    bridge.nWindowSetAppearance(nativeHandle, a.jniValue)

  /**
   * Make the view with the given native handle the window's first responder.
   * `0L` releases first responder.
   */
  def focusView(viewHandle: Long): Unit =
    bridge.nWindowSetFirstResponder(nativeHandle, viewHandle)

  // --- close event ------------------------------------------------------
  override def onClose(listener: () => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    closeListeners.put(sub.handle, listener)
    installCloseListenerIfNeeded()
    sub

  /** Remove a previously registered close listener. */
  override def offClose(sub: Subscription): Unit =
    if sub != null then closeListeners.remove(sub.handle)

  /** How many close listeners are attached. Primarily for tests. */
  def closeListenerCount: Int = closeListeners.size

  // --- IDE surface drop event ----------------------------------------------
  // A drag session carrying an IDE surface payload on the custom surface type
  // can be dropped on this window's content view. The native callback is
  // installed once, on the first registration (the same shape as the close
  // listener).
  /** Drop listeners keyed by subscription handle. */
  private val dropListeners =
    new ConcurrentHashMap[Long, (String, Int, Int) => Unit]()
  private val dropListenerInstalled = new AtomicBoolean(false)

  /**
   * Register a surface-drop listener: the listener is invoked with the
   * dropped payload's text when an IDE surface lands on this window.
   */
  def onDrop(listener: (String, Int, Int) => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    dropListeners.put(sub.handle, listener)
    installDropListenerIfNeeded()
    sub

  /** Register a payload-only drop listener. */
  def onDrop(listener: String => Unit): Subscription =
    onDrop((data, _, _) => listener(data))

  /** Remove a previously registered panel-drop listener. */
  def offDrop(sub: Subscription): Unit =
    if sub != null then dropListeners.remove(sub.handle)

  /** How many panel-drop listeners are attached. Primarily for tests. */
  def dropListenerCount: Int = dropListeners.size

  private def installDropListenerIfNeeded(): Unit =
    if dropListenerInstalled.get() then return
    dropListenerInstalled.set(true)
    val callback = new WindowDropCallback:
      // The native layer reports the drop on the AppKit main thread; the
      // handle filter keeps events from crossing between windows.
      override def onDrop(handle: Long, data: String, x: Int, y: Int): Unit =
        if handle == nativeHandle then
          dropListeners.forEach((_, l) => l(data, x, y))
    bridge.nWindowSetDropCallback(nativeHandle, callback)

  /** Await the window being closed, up to `timeoutMs`. Used by examples. */
  def awaitClose(timeoutMs: Long = 3600000L): Boolean =
    closedSignal.await(timeoutMs, TimeUnit.MILLISECONDS)

  /** True once the window has been closed. */
  def isClosed: Boolean = closeFired.get()

  private val closeListenerInstalled = new AtomicBoolean(false)

  private def installCloseListenerIfNeeded(): Unit =
    if closeListenerInstalled.get() then return
    closeListenerInstalled.set(true)
    val callback = new WindowCloseCallback:
      override def onClose(): Unit = notifyClosed()
    bridge.nWindowSetCloseCallback(nativeHandle, callback)

  private def notifyClosed(): Unit =
    if closeFired.compareAndSet(false, true) then
      Window.untrack(this)
      closeListeners.forEach((_, l) => l())
      closedSignal.countDown()

object Window:
  private val instances = scala.collection.mutable.LinkedHashMap.empty[Long, Window]

  private[osui] def closeAllForTests(): Unit =
    val open = instances.synchronized:
      val result = instances.values.toSeq
      instances.clear()
      result
    open.foreach: window =>
      window.close()
      window.dispose()
    Dialog.closeAllForTests()

  private[ui] def untrack(window: Window): Unit =
    instances.synchronized(instances.remove(window.id))

  /**
   * Create a window of the given size.
   *
   * `at` defaults to `null`, meaning "let the toolkit place it": the window is
   * then centred on screen by [[Window.open]].
   */
  def create(title: String, width: Int, height: Int, at: Point = null): Window =
    val bridge = Ui.nativeBridge
    val (x, y) = if at == null then (0, 0) else (at.x, at.y)
    val handle = bridge.nWindowCreate(title, x, y, width, height)
    val window = new Window(handle, bridge)
    instances.synchronized(instances.update(handle, window))
    window