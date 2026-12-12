package osui.ui

import osui.common.ActionEvent
import osui.common.CheckState
import osui.common.Subscription
import osui.common.ToggleEvent
import osui.common.UiRadioMenuItem
import osui.macos.ActionCallback
import osui.macos.JniBridge
import osui.macos.ToggleCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A menu item that represents one member of a mutually exclusive selection —
 * a radio item.
 *
 * A radio item is created inside a [[MenuRadioGroup]] and is always On or Off:
 * selecting it clears the group's other members. A member cleared by the
 * group's exclusivity fires nothing of its own: only the item the user acted
 * on reports an event.
 *
 * Like a [[CheckMenuItem]], activating a radio item does both: it fires its
 * activation event and moves its state. Selecting an already-selected member
 * is a no-op state-wise and the group dedupes the repeat selection event.
 *
 * The native layer installs one callback per item and echoes the item's
 * native handle; this class fans each single native callback out to every
 * registered listener.
 */
final class RadioMenuItem private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiRadioMenuItem with DisposableSupport:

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

  override def selected: Boolean = bridge.nMenuItemGetChecked(nativeHandle)
  override def setSelected(selected: Boolean): Unit =
    bridge.nMenuItemSetChecked(nativeHandle, selected)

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