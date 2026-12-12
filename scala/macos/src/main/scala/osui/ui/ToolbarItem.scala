package osui.ui

import osui.common.ActionEvent
import osui.common.Subscription
import osui.common.UiToolbarItem
import osui.macos.ActionCallback
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A single item in a toolbar — a bordered, clickable button that, when the user
 * activates it, fires an [[ActionEvent]].
 *
 * Like the [[Toolbar]] it belongs to, an item is carried by the window rather
 * than parented into a view: on macOS it is an `NSToolbarItem` in the toolbar.
 * Its title is the label the toolbar shows for it, and writing the title renames
 * it.
 *
 * The native layer installs one callback per item and echoes the item's native
 * handle; this class fans that single native callback out to every registered
 * listener.
 */
final class ToolbarItem private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiToolbarItem with DisposableSupport:

  /** Listeners registered against this item, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, ActionEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)
  private val subCounter = new AtomicLong(0L)

  override def id: Long = componentId

  override def title: String = bridge.nToolbarItemGetTitle(nativeHandle)
  override def title_=(s: String): Unit = bridge.nToolbarItemSetTitle(nativeHandle, s)

  /** Register an action listener; installs the native callback once. */
  override def onAction(listener: ActionEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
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
      // The native layer echoes the handle; the routing key is this item,
      // so events cannot cross between items.
      override def onClick(handle: Long): Unit =
        if handle == nativeHandle then
          val evt = ActionEvent(componentId, title)
          listeners.forEach((_, l) => l(evt))
    bridge.nSetActionCallback(nativeHandle, callback)