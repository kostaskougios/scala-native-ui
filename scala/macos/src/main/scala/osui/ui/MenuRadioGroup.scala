package osui.ui

import osui.common.SelectionChangeEvent
import osui.common.Subscription
import osui.common.UiMenuRadioGroup
import osui.common.UiRadioMenuItem
import osui.common.WidgetIds
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * A mutually exclusive selection of [[RadioMenuItem]]s.
 *
 * Unlike a [[RadioButtonGroup]], the group has no native object of its own:
 * AppKit has no simple native radio-group for menus, so the exclusivity is
 * owned on the Scala side — selecting a member clears the others, one silent
 * native write at a time.
 *
 * The group remembers which member the listeners were last told about, so a
 * click on the already-selected member does not fire a repeat event.
 */
final class MenuRadioGroup private[osui] (
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiMenuRadioGroup:

  /** The group's members, in creation order. */
  private val members = scala.collection.mutable.ArrayBuffer.empty[RadioMenuItem]

  /** Selection listeners keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, SelectionChangeEvent => Unit]()
  private val subCounter = new AtomicLong(0L)

  /** The selection index the listeners were last told about; -1 = none. */
  private val lastReportedIndex = new AtomicInteger(-1)

  override def id: Long = componentId

  override def items: Seq[UiRadioMenuItem] =
    members.synchronized(members.toSeq)

  /**
   * Adopt a freshly created radio item: remember it and hook its toggle events
   * so the group can report selection changes. Called by
   * [[Menu.addRadioItem]].
   */
  private[osui] def adopt(item: RadioMenuItem): Unit = members.synchronized:
    members += item
    // The selection may already hold this item (created selected); the
    // baseline follows it silently so the first user click is not mistaken
    // for a repeat of a selection the listeners never saw.
    lastReportedIndex.set(selectedIndex)
    item.onStateChanged: event =>
      // Only a user-driven selection reaches here: a programmatic write is
      // silent (the native layer never fires the callback for it).
      if event.newState.isTicked then reconcileSelection(event.componentId)

  override def selectedIndex: Int =
    members.synchronized(members.indexWhere(_.selected))

  override def selectIndex(index: Int): Unit =
    members.synchronized:
      if index >= 0 && index < members.size then
        members.zipWithIndex.foreach: (m, i) =>
          // Selecting through the group clears the other members; the write
          // is silent, but the group still remembers what it last reported
          // so a later user click is not mistaken for a repeat.
          m.setSelected(i == index)
        lastReportedIndex.set(index)

  override def selected: Option[UiRadioMenuItem] =
    members.synchronized(members.find(_.selected))

  /** Register a selection listener. */
  override def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    sub

  /** Remove a previously registered listener. */
  override def offSelectionChanged(sub: Subscription): Unit =
    if sub != null then listeners.remove(sub.handle)

  /** How many selection listeners are attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  /**
   * Report the selection the user just made, unless it is the one the
   * listeners were last told about. Reached from a member's toggle event, so
   * only a user-driven selection gets here.
   *
   * The clicked member is found by the id the event carries rather than by
   * scanning for the selected one: with no native exclusivity more than one
   * member can be selected for the brief moment between the click and the
   * clear below.
   */
  private def reconcileSelection(clickedId: Long): Unit =
    val index = members.synchronized(members.indexWhere(_.id == clickedId))
    if index < 0 then return
    // Clear the members the user did not act on; each write is silent.
    members.synchronized:
      members.zipWithIndex.foreach: (m, i) =>
        if i != index then m.setSelected(false)
    if index != lastReportedIndex.get() then
      lastReportedIndex.set(index)
      val evt = SelectionChangeEvent(componentId, index)
      listeners.forEach((_, l) => l(evt))

object MenuRadioGroup:
  /**
   * Create an empty radio group.
   *
   * The group has no native object of its own — the exclusivity is owned on
   * the Scala side — so it needs no parent and no native handle.
   */
  def create(): MenuRadioGroup =
    val bridge = Ui.nativeBridge
    new MenuRadioGroup(bridge, WidgetIds.next())