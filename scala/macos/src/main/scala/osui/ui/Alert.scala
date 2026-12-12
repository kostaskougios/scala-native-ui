package osui.ui

import osui.common.AlertEvent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiAlert
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.AlertCallback
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong

/**
 * An alert / message box — `NSAlert` on macOS, a `MessageBox` on Windows, a
 * `GtkMessageDialog` on Linux.
 *
 * An alert is a short message (optionally with an informative sub-line) and a
 * row of buttons, shown *modally*: [[exec]] blocks until the user clicks one
 * of the buttons and returns that button's index (0-based, in the order the
 * buttons were added). The same index arrives on [[onButton]].
 *
 * [[text]] is the alert's message, and writing it replaces the message. The
 * buttons are fixed at creation — a message box's buttons are part of the
 * question it asks, so they are not changed afterwards.
 *
 * An alert is not enabled or disabled as a whole, it is placed by the toolkit
 * rather than by the application (so [[bounds]] is a stored rect that
 * round-trips), and it carries no accessibility label or role of its own.
 */
final class Alert private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiAlert with DisposableSupport:

  /** Listeners registered against this alert, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, AlertEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)
  private val subCounter = new AtomicLong(0L)

  // A message box is placed by the toolkit, not by the application, so it has
  // no native frame of its own: its bounds are a stored rect that round-trips.
  // The same holds for visibility — an alert is shown by [[exec]], not by an
  // application-controlled flag — so [[isVisible]] / [[setVisible]] are a
  // stored flag that round-trips.
  private val boundsRect = new AtomicReference(Rectangle(0, 0, 0, 0))
  private val visibleFlag = new AtomicBoolean(false)

  override def id: Long = componentId
  // An alert carries no accessibility label / role of its own — NSAlert does
  // not respond to the accessibility selectors — so the generic hooks are a
  // safe no-op: an empty label, an "AXUnknown" role.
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

  // An alert's "text" *is* its message. An alert is not enabled or disabled as
  // a whole.
  override def text: String = message
  override def text_=(s: String): Unit = message = s
  override def isEnabled: Boolean = true
  override def setEnabled(enabled: Boolean): Unit = ()

  override def message: String = bridge.nAlertGetMessage(nativeHandle)
  override def message_=(s: String): Unit = bridge.nAlertSetMessage(nativeHandle, s)

  override def informativeText: String = bridge.nAlertGetInformativeText(nativeHandle)
  override def informativeText_=(s: String): Unit =
    bridge.nAlertSetInformativeText(nativeHandle, s)

  override def buttons: Seq[String] = bridge.nAlertGetButtons(nativeHandle).toSeq

  /**
   * Run the alert modally, blocking the calling thread until the user clicks a
   * button, then return that button's index (0-based). The same index arrives
   * on [[onButton]].
   */
  override def exec(): Int = bridge.nAlertExec(nativeHandle)

  override def isVisible: Boolean = visibleFlag.get()
  override def setVisible(visible: Boolean): Unit = visibleFlag.set(visible)

  override def bounds: Rectangle = boundsRect.get()
  override def setBounds(r: Rectangle): Unit = boundsRect.set(r)

  /** Register a button listener; installs the native callback once. */
  override def onButton(listener: AlertEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offButton(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nAlertSetButtonCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new AlertCallback:
      // The native layer reports the clicked button's index; the routing key is
      // this widget, so events cannot cross between alerts.
      override def onAlertButton(index: Int): Unit =
        val evt = AlertEvent(componentId, index)
        listeners.forEach((_, l) => l(evt))
    bridge.nAlertSetButtonCallback(nativeHandle, callback)

object Alert:
  /**
   * Create an alert with the given message, buttons and (optional) informative
   * sub-line. The buttons are fixed at creation: a message box's buttons are
   * part of the question it asks. At least one button is required — an alert
   * with no buttons could never be dismissed.
   */
  def create(
      message: String,
      buttons: Seq[String],
      informativeText: String = ""
  ): Alert =
    require(buttons.nonEmpty, "an alert needs at least one button")
    val bridge = Ui.nativeBridge
    val handle = bridge.nAlertCreate(message, informativeText, buttons.toArray)
    new Alert(handle, bridge, WidgetIds.next())