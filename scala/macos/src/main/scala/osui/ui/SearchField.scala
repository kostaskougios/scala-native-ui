package osui.ui

import osui.common.ActionEvent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiSearchField
import osui.common.ValueChangeEvent
import osui.common.WidgetIds
import osui.macos.ActionCallback
import osui.macos.JniBridge
import osui.macos.TextChangeCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A search field — `NSSearchField` on macOS, a search `EDIT` control on
 * Windows, a `GtkSearchEntry` on Linux.
 *
 * The search sibling of [[TextField]]: the same single-line text surface and
 * the same text-change event, plus the distinctive search behaviour — the user
 * submits what they typed (presses Return), which fires [[onSearch]]. The
 * native layer installs one observer per field for the text change and one
 * action target for the submit; this class fans each native callback out to
 * every registered listener of its kind.
 */
final class SearchField private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiSearchField with DisposableSupport:

  /** Text-change listeners, keyed by subscription handle. */
  private val textListeners = new ConcurrentHashMap[Long, ValueChangeEvent => Unit]()
  /** Search (submit) listeners, keyed by subscription handle. */
  private val searchListeners = new ConcurrentHashMap[Long, ActionEvent => Unit]()
  private val textInstallMarker = new AtomicBoolean(false)
  private val searchInstallMarker = new AtomicBoolean(false)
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

  override def text: String = bridge.nSearchFieldGetText(nativeHandle)
  override def text_=(s: String): Unit = bridge.nSearchFieldSetText(nativeHandle, s)

  override def isEnabled: Boolean = bridge.nSearchFieldIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nSearchFieldSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nSearchFieldIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nSearchFieldSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nSearchFieldGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nSearchFieldSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def placeholder: String = bridge.nSearchFieldGetPlaceholder(nativeHandle)
  override def placeholder_=(s: String): Unit =
    bridge.nSearchFieldSetPlaceholder(nativeHandle, s)

  override def isEditable: Boolean = bridge.nSearchFieldIsEditable(nativeHandle)
  override def setEditable(editable: Boolean): Unit =
    bridge.nSearchFieldSetEditable(nativeHandle, editable)

  /** Register a text-change listener; installs the native callback once. */
  override def onTextChanged(listener: ValueChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    textListeners.put(sub.handle, listener)
    ensureTextListenerInstalled()
    sub

  /** Remove a text-change listener and detach from native when none remain. */
  override def offTextChanged(sub: Subscription): Unit =
    if sub != null then
      textListeners.remove(sub.handle)
      if textListeners.isEmpty then bridge.nSearchFieldSetTextChangeCallback(nativeHandle, null)

  /** Register a search (submit) listener; installs the native callback once. */
  override def onSearch(listener: ActionEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    searchListeners.put(sub.handle, listener)
    ensureSearchListenerInstalled()
    sub

  /** Remove a search listener and detach from native when none remain. */
  override def offSearch(sub: Subscription): Unit =
    if sub != null then
      searchListeners.remove(sub.handle)
      if searchListeners.isEmpty then bridge.nSetActionCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = textListeners.size + searchListeners.size

  private def ensureTextListenerInstalled(): Unit =
    if textInstallMarker.get() then return
    textInstallMarker.set(true)
    val callback = new TextChangeCallback:
      // The native layer only reports the two strings; the routing key is
      // this widget, so events cannot cross between fields.
      override def onTextChanged(oldValue: String, newValue: String): Unit =
        val evt = ValueChangeEvent(componentId, oldValue, newValue)
        textListeners.forEach((_, l) => l(evt))
    bridge.nSearchFieldSetTextChangeCallback(nativeHandle, callback)

  private def ensureSearchListenerInstalled(): Unit =
    if searchInstallMarker.get() then return
    searchInstallMarker.set(true)
    val callback = new ActionCallback:
      // The native layer reports the handle that fired; only this widget's
      // listeners are routed it, so events cannot cross between fields.
      override def onClick(handle: Long): Unit =
        if handle == nativeHandle then
          val evt = ActionEvent(componentId, text)
          searchListeners.forEach((_, l) => l(evt))
    bridge.nSetActionCallback(nativeHandle, callback)

object SearchField:
  /**
   * Create a search field inside `parent`, using the given frame. A search
   * field starts empty.
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds,
      placeholder: String = ""
  ): SearchField =
    val bridge = Ui.nativeBridge
    val handle = bridge.nSearchFieldCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val field = new SearchField(handle, bridge, WidgetIds.next())
    if placeholder != null && placeholder.nonEmpty then field.placeholder = placeholder
    field

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 260, 28)