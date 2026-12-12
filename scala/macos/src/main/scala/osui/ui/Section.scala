package osui.ui

import osui.common.CheckState
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.ToggleEvent
import osui.common.UiComponent
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiSection
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.ToggleCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import scala.collection.mutable.ArrayBuffer

/**
 * A collapsible / disclosure section — an `NSView` carrying a disclosure
 * header on macOS, an expander on Windows, a `GtkExpander` on Linux.
 *
 * A section is a container whose children are shown when the section is
 * expanded and hidden when it is collapsed. Its header carries a disclosure
 * triangle and the section's [[text]]; clicking the header flips the expanded
 * state and fires [[onStateChanged]]. A section holds any number of children
 * and adopts them the same way the [[Stack]] and [[Border]] do — a child
 * created in one container can be moved into a section.
 *
 * The expanded state is the section's only state, and it is a plain on/off:
 * expanded (the children shown) maps to [[CheckState.On]] and collapsed (the
 * children hidden) to [[CheckState.Off]], so the section reports through the
 * same [[ToggleEvent]] the check box, switch and radio use. A freshly created
 * section is expanded.
 *
 * As with every stateful widget here, a programmatic write
 * ([[setExpanded]] / [[text_=`]]) is silent: only a user-driven header click
 * reports an event. The native layer installs one callback per section and
 * echoes the section's native handle; this class fans that single native
 * callback out to every registered listener.
 */
final class Section private[osui] (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiSection with DisposableSupport:

  /** The section's children, in creation order. */
  private val kids = ArrayBuffer.empty[UiComponent]

  // Disposal cascades down the tree: every child is disposed first, then the
  // container's own native object — releasing the parent first would leave
  // the children's views pointing at a released superview.
  override def dispose(): Unit =
    kids.synchronized(kids.foreach(_.dispose()))
    super.dispose()

  /** Listeners registered against this section, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, ToggleEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)
  private val subCounter = new AtomicLong(0L)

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
  override def children: Seq[UiComponent] = kids.synchronized(kids.toSeq)

  /**
   * Adopt `child` into the section. A child added while the section is
   * collapsed starts hidden, like one the native layer already hides.
   */
  override def add(child: UiComponent): Unit = kids.synchronized:
    bridge.nSectionAddChild(nativeHandle, child.nativeHandle)
    if !kids.contains(child) then kids += child

  /** Detach `child` from the section, if it is a child. */
  override def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then
      bridge.nSectionRemoveChild(nativeHandle, child.nativeHandle)
      kids.remove(idx)

  // The section's title is the text shown in its disclosure header.
  override def text: String = bridge.nSectionGetTitle(nativeHandle)
  override def text_=(s: String): Unit = bridge.nSectionSetTitle(nativeHandle, s)

  override def isEnabled: Boolean = bridge.nSectionIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nSectionSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nSectionIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nSectionSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nSectionGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nSectionSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def isExpanded: Boolean = bridge.nSectionIsExpanded(nativeHandle)
  override def setExpanded(expanded: Boolean): Unit =
    bridge.nSectionSetExpanded(nativeHandle, expanded)

  /** Register a toggle listener; installs the native callback once. */
  override def onStateChanged(listener: ToggleEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offStateChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nSectionSetStateChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new ToggleCallback:
      // The native layer reports the two state codes; the routing key is this
      // widget, so events cannot cross between sections.
      override def onStateChanged(oldState: Int, newState: Int): Unit =
        val evt = ToggleEvent(
          componentId,
          CheckState.fromJni(oldState),
          CheckState.fromJni(newState)
        )
        listeners.forEach((_, l) => l(evt))
    bridge.nSectionSetStateChangedCallback(nativeHandle, callback)

object Section:
  /**
   * Create a section inside `parent`, using the given frame.
   *
   * @param title    the text shown in the section's disclosure header
   * @param expanded initial expanded state; defaults to expanded
   */
  def create(
      title: String,
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds,
      expanded: Boolean = true
  ): Section =
    val bridge = Ui.nativeBridge
    val handle = bridge.nSectionCreate(
      parent.nativeHandle, title, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val section = new Section(handle, bridge, WidgetIds.next())
    if !expanded then section.setExpanded(false)
    section

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 160)