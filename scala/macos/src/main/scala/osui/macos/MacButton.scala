package osui.macos

import osui.common._

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.{AtomicLong => JAtomicLong}

/**
 * macOS implementation of a push button backed by an AppKit `NSButton`.
 *
 * All AppKit calls are marshalled to the main thread inside the native
 * module. The Scala object holds an opaque native `handle` and a Scala-level
 * `componentId`; the native layer routes events by *handle*, and this class
 * fans a single native callback out to every registered listener.
 */
final class MacButton private (
    private[macos] val nativeHandle: Long,
    private[macos] val bridge: JniBridge,
    val componentId: Long
) extends ActionComponent {

  /** Listeners registered against this button, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, ActionEvent => Unit]()

  override def id: Long = componentId

  override def text: String = bridge.nButtonGetTitle(nativeHandle)
  override def text_=(s: String): Unit = bridge.nButtonSetTitle(nativeHandle, s)

  override def isEnabled: Boolean = bridge.nButtonIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nButtonSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nButtonIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nButtonSetVisible(nativeHandle, visible)

  override def bounds: Rectangle = {
    val buf = Array.fill(4)(0)
    bridge.nButtonGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  }
  override def setBounds(r: Rectangle): Unit =
    bridge.nButtonSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  /**
   * Register an action listener. The native callback is installed once; it
   * dispatches to every registered listener for this button.
   */
  override def onAction(listener: ActionEvent => Unit): Subscription = {
    val sub = Subscription(MacButton.nextSubscription)
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub
  }

  /** Remove a previously registered listener and detach from native when empty. */
  override def offAction(sub: Subscription): Unit = {
    if (sub != null) {
      listeners.remove(sub.handle)
      if (listeners.isEmpty) bridge.nSetActionCallback(nativeHandle, null)
    }
  }

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit = {
    if (installMarker.get()) return
    installMarker.set(true)
    bridge.nSetActionCallback(
      nativeHandle,
      new ActionCallback {
        override def onClick(handle: Long): Unit = {
          if (handle == nativeHandle) {
            val evt = ActionEvent(componentId, text)
            listeners.forEach((_, l) => l(evt))
          }
        }
      }
    )
  }

  private val installMarker = new java.util.concurrent.atomic.AtomicBoolean(false)
}

object MacButton {
  private val subCounter = new JAtomicLong(0L)
  private[macos] def nextSubscription: Long = subCounter.incrementAndGet()

  /** Create a button inside `parent`, using the given frame. */
  def create(title: String, parent: MacWindow, bounds: Rectangle = DefaultBounds): MacButton = {
    val bridge = MacOs.nativeBridge
    val handle = bridge.nButtonCreate(
      parent.nativeHandle, title, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new MacButton(handle, bridge, WidgetIds.next())
  }

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 140, 40)
}