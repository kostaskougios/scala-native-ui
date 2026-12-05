package osui.macos

import osui.common._

/**
 * macOS implementation of a push button backed by an AppKit `NSButton`.
 *
 * All calls are marshalled to the AppKit main thread inside the native
 * module. The Scala object holds an opaque native `handle` and a `componentId`
 * used to route click events back into Scala.
 */
final class MacButton private (
    private[macos] val nativeHandle: Long,
    private[macos] val bridge: JniBridge,
    val componentId: Long
) extends ActionComponent {

  private var registered: Option[Subscription] = None

  override def id: Long = componentId

  override def text: String = bridge.nButtonGetTitle(nativeHandle)
  override def text_=(s: String): Unit = bridge.nButtonSetTitle(nativeHandle, s)

  override def isEnabled: Boolean = bridge.nButtonIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nButtonSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = nativeIsVisible
  override def setVisible(visible: Boolean): Unit = {
    nativeIsVisible = visible
    bridge.nButtonSetVisible(nativeHandle, visible)
  }
  private var nativeIsVisible: Boolean = true

  override def bounds: Rectangle =
    // Bounds are managed by the window layout in this session's scope.
    Rectangle(0, 0, 0, 0)

  override def setBounds(r: Rectangle): Unit =
    bridge.nButtonSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def onAction(listener: ActionEvent => Unit): Subscription = {
    val sub = Subscription(MacButton.nextHandle)
    bridge.nSetActionCallback(
      nativeHandle,
      new ActionCallback {
        override def onClick(cid: Long): Unit =
          if (cid == componentId) listener(ActionEvent(cid, text))
      }
    )
    registered = Some(sub)
    sub
  }

  override def offAction(sub: Subscription): Unit = {
    registered = None
  }
}

object MacButton {
  private val handleCounter = new java.util.concurrent.atomic.AtomicLong(0L)
  private[macos] def nextHandle: Long = handleCounter.incrementAndGet()

  def create(title: String, parent: MacWindow): MacButton = {
    val bridge = MacOs.nativeBridge
    val handle = bridge.nButtonCreate(parent.nativeHandle, title, 20, 20, 140, 40)
    new MacButton(handle, bridge, WidgetIds.next())
  }
}