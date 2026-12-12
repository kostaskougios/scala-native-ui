package osui.ui

import osui.common.ActionEvent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiImageView
import osui.common.WidgetIds
import osui.macos.ActionCallback
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * An image / icon view — `NSImageView` on macOS, a static image control on
 * Windows, a `GtkImage` / `GtkIconView` on Linux.
 *
 * The image view shows an image and reports a click on it. [[image]] is the
 * image's bytes (the encoded image data, e.g. PNG); writing it replaces the
 * displayed image. An image view has no title: [[text]] is always empty and
 * writing it is ignored.
 *
 * Clicking the image fires [[onAction]]. As with every stateful widget here, a
 * programmatic write ([[image_=`]]) is silent: only a user-driven click reports
 * an event.
 *
 * The native layer routes the click through the shared click dispatch (the same
 * one the button and search field use) and echoes the same native handle; this
 * class fans that single native callback out to every registered listener.
 */
final class ImageView private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiImageView with DisposableSupport:

  /** Listeners registered against this image view, keyed by subscription handle. */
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

  // An image view shows an image, not text: `text` is always empty, and writing
  // it is ignored (there is no title to set).
  override def text: String = ""
  override def text_=(s: String): Unit = ()

  override def isEnabled: Boolean = bridge.nImageViewIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nImageViewSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nImageViewIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nImageViewSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nImageViewGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nImageViewSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def image: Array[Byte] = bridge.nImageViewGetImage(nativeHandle)
  override def image_=(bytes: Array[Byte]): Unit =
    bridge.nImageViewSetImage(nativeHandle, bytes)

  /** Register an action listener; installs the native callback once. */
  override def onAction(listener: ActionEvent => Unit): Subscription =
    val sub = Subscription(ImageView.nextSubscription)
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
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
      // The native layer reports the click; the routing key is this widget, so
      // events cannot cross between image views.
      override def onClick(handle: Long): Unit =
        if handle == nativeHandle then
          val evt = ActionEvent(componentId, text)
          listeners.forEach((_, l) => l(evt))
    bridge.nSetActionCallback(nativeHandle, callback)

object ImageView:
  private val subCounter = new AtomicLong(0L)
  private[osui] def nextSubscription: Long = subCounter.incrementAndGet()

  /**
    * Create an image view inside `parent`, using the given frame.
    *
    * @param bytes the image's bytes (the encoded image data, e.g. PNG); an
    *              empty array starts with no image
    */
  def create(
      bytes: Array[Byte],
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): ImageView =
    val bridge = Ui.nativeBridge
    val handle = bridge.nImageViewCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val imageView = new ImageView(handle, bridge, WidgetIds.next())
    imageView.image = bytes
    imageView

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 160, 120)