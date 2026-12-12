package osui.ui

import osui.common.SelectionChangeEvent
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiRadioButton
import osui.common.UiRadioButtonGroup
import osui.common.WidgetIds
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * A mutually exclusive selection of [[RadioButton]]s — an AppKit
 * superview/action group on macOS, a `WS_GROUP` chain on Windows, a
 * `GtkRadioButtonGroup` on Linux.
 *
 * Each group gets its own native exclusivity key, so several groups can live
 * in one window without interfering. The group remembers which member the
 * listeners were last told about, so a click on the already-selected member
 * (which the toolkit may still report) does not fire a repeat event.
 */
final class RadioButtonGroup private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiRadioButtonGroup with DisposableSupport:

  /** The group's members, in creation order. */
  private val members = scala.collection.mutable.ArrayBuffer.empty[RadioButton]

  // Disposal cascades: the group's members go first, then the group itself —
  // the group's native release drops every member's action target, and each
  // target retains the group, so the members must be gone before it is.
  override def dispose(): Unit =
    members.synchronized(members.foreach(_.dispose()))
    super.dispose()

  /** Selection listeners keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, SelectionChangeEvent => Unit]()
  private val subCounter = new AtomicLong(0L)

  /** The selection index the listeners were last told about; -1 = none. */
  private val lastReportedIndex = new AtomicInteger(-1)

  override def id: Long = componentId

  override def buttons: Seq[UiRadioButton] =
    members.synchronized(members.toSeq)

  /**
   * Adopt a freshly created button: remember it and hook its toggle events so
   * the group can report selection changes. Called by [[RadioButton.create]].
   */
  private[osui] def adopt(radio: RadioButton): Unit = members.synchronized:
    members += radio
    // The selection may already hold this button (created selected); the
    // baseline follows it silently so the first user click is not mistaken
    // for a repeat of a selection the listeners never saw.
    lastReportedIndex.set(selectedIndex)
    radio.onStateChanged: event =>
      // Only a user-driven selection reaches here: a programmatic write is
      // silent (the native layer never fires the callback for it).
      if event.newState.isTicked then reconcileSelection()

  override def selectedIndex: Int =
    members.synchronized(members.indexWhere(_.isSelected))

  override def selectIndex(index: Int): Unit =
    val member = members.synchronized:
      if index >= 0 && index < members.size then Some(members(index)) else None
    member.foreach: m =>
      // Selecting through the native layer clears the other members; the
      // write is silent, but the group still remembers what it last
      // reported so a later user click is not mistaken for a repeat.
      m.setSelected(true)
      lastReportedIndex.set(index)

  override def selected: Option[UiRadioButton] =
    members.synchronized(members.find(_.isSelected))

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
   * Report the current selection to the listeners, unless it is the one they
   * were last told about. Reached from a member's toggle event, so only a
   * user-driven selection gets here.
   */
  private def reconcileSelection(): Unit =
    val index = selectedIndex
    if index != lastReportedIndex.get() then
      lastReportedIndex.set(index)
      val evt = SelectionChangeEvent(componentId, index)
      listeners.forEach((_, l) => l(evt))

object RadioButtonGroup:
  /**
   * Create an empty radio group hosted by `parent`.
   *
   * Each group gets its own native exclusivity key, so several groups can
   * live in one window without interfering.
   */
  def create(parent: UiContainer): RadioButtonGroup =
    val bridge = Ui.nativeBridge
    val handle = bridge.nRadioGroupCreate(parent.nativeHandle)
    new RadioButtonGroup(handle, bridge, WidgetIds.next())