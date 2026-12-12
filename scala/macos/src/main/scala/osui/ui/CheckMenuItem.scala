package osui.ui

import osui.common.ActionEvent
import osui.common.CheckState
import osui.common.Subscription
import osui.common.ToggleEvent
import osui.common.UiCheckMenuItem
import osui.macos.ActionCallback
import osui.macos.JniBridge
import osui.macos.ToggleCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A menu item that can be ticked — a check item.
 *
 * Unlike a plain [[MenuItem]], whose event is a one-off activation, a check
 * item reports the state it moved to, together with the state it moved from.
 * As with every stateful control, a programmatic write ([[checked_=`]]) is
 * silent: only a user-driven toggle reports an event.
 *
 * Activating a check item does both: it fires its activation event and moves
 * its state, the same pair AppKit reports when a check menu item is clicked.
 *
 * The native layer installs one callback per item and echoes the item's
 * native handle; this class fans each single native callback out to every
 * registered listener.
 */
final class CheckMenuItem private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiCheckMenuItem with DisposableSupport:

  /** Activation listeners, keyed by subscription handle. */
  private val actionListeners = new ConcurrentHashMap[Long, ActionEvent => Unit]()
  /** Toggle listeners, keyed by subscription handle. */
  private val toggleListeners = new ConcurrentHashMap[Long, ToggleEvent => Unit]()
  private val actionInstallMarker = new AtomicBoolean(false)
  private val toggleInstallMarker = new AtomicBoolean(false)
  private val subCounter = new AtomicLong(0L)

  override def id: Long = componentId

  override def title: String = bridge.nMenuItemGetTitle(nativeHandle)
  override def title_=(s: String): Unit = bridge.nMenuItemSetTitle(nativeHandle, s)

  override def checked: Boolean = bridge.nMenuItemGetChecked(nativeHandle)
  override def checked_=(checked: Boolean): Unit =
    bridge.nMenuItemSetChecked(nativeHandle, checked)

  /** Register an activation listener; installs the native callback once. */
  override def onAction(listener: ActionEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    actionListeners.put(sub.handle, listener)
    ensureActionListenerInstalled()
    sub

  /** Remove an activation listener and detach from native when none remain. */
  override def offAction(sub: Subscription): Unit =
    if sub != null then
      actionListeners.remove(sub.handle)
      if actionListeners.isEmpty then bridge.nSetActionCallback(nativeHandle, null)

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

  /** Register a toggle listener; installs the native callback once. */
  override def onStateChanged(listener: ToggleEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    toggleListeners.put(sub.handle, listener)
    ensureToggleListenerInstalled()
    sub

  /** Remove a toggle listener and detach from native when none remain. */
  override def offStateChanged(sub: Subscription): Unit =
    if sub != null then
      toggleListeners.remove(sub.handle)
      if toggleListeners.isEmpty then
        bridge.nMenuItemSetStateChangedCallback(nativeHandle, null)

  /** How many activation listeners are attached. Primarily for tests. */
  def actionListenerCount: Int = actionListeners.size

  /** How many toggle listeners are attached. Primarily for tests. */
  def toggleListenerCount: Int = toggleListeners.size

  private def ensureActionListenerInstalled(): Unit =
    if actionInstallMarker.get() then return
    actionInstallMarker.set(true)
    val callback = new ActionCallback:
      // The native layer echoes the handle; the routing key is this item,
      // so events cannot cross between items.
      override def onClick(handle: Long): Unit =
        if handle == nativeHandle then
          val evt = ActionEvent(componentId, title)
          actionListeners.forEach((_, l) => l(evt))
    bridge.nSetActionCallback(nativeHandle, callback)

  private def ensureToggleListenerInstalled(): Unit =
    if toggleInstallMarker.get() then return
    toggleInstallMarker.set(true)
    val callback = new ToggleCallback:
      // The native layer reports the two state codes; the routing key is
      // this item, so events cannot cross between items.
      override def onStateChanged(oldState: Int, newState: Int): Unit =
        val evt = ToggleEvent(
          componentId,
          CheckState.fromJni(oldState),
          CheckState.fromJni(newState)
        )
        toggleListeners.forEach((_, l) => l(evt))
    bridge.nMenuItemSetStateChangedCallback(nativeHandle, callback)