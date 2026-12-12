package osui.ui

import osui.common.ActionEvent
import osui.common.Subscription
import osui.common.UiMenuItem
import osui.macos.ActionCallback
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A single item in a menu's dropdown — a plain line of text that, when the
 * user activates it, fires an [[ActionEvent]].
 *
 * Like the [[Menu]] and [[MenuBar]] it belongs to, a menu item is headless:
 * it has no geometry and no parent of its own — it is a line in a dropdown,
 * not a widget in a window. On macOS it is an `NSMenuItem` in the menu's
 * submenu; on Windows a popup-menu entry, on Linux a `GtkMenuItem`.
 *
 * The native layer installs one callback per item and echoes the item's
 * native handle; this class fans that single native callback out to every
 * registered listener.
 */
final class MenuItem private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiMenuItem with DisposableSupport:

  /** Listeners registered against this item, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, ActionEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)
  private val subCounter = new AtomicLong(0L)

  override def id: Long = componentId

  override def title: String = bridge.nMenuItemGetTitle(nativeHandle)
  override def title_=(s: String): Unit = bridge.nMenuItemSetTitle(nativeHandle, s)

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

  /**
   * Turn the item into a standard editing action: activating it runs the
   * toolkit's own editing command on the focused widget instead of firing an
   * [[ActionEvent]]. Recognized names: "undo", "redo", "cut", "copy", "paste",
   * "selectAll".
   */
  override def setStandardAction(action: String): Unit =
    bridge.nMenuItemSetStandardAction(nativeHandle, action)

  /**
   * Set the keyboard shortcut the item shows and answers to: the characters
   * typed with the modifiers held (a [[osui.common.KeyModifiers]] bitmask). An
   * empty `chars` removes the shortcut.
   */
  override def setKeyEquivalent(chars: String, modifiers: Int): Unit =
    bridge.nMenuItemSetKeyEquivalent(nativeHandle, chars, modifiers)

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