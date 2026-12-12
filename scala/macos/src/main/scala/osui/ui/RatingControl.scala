package osui.ui

import osui.common.Rectangle
import osui.common.RatingChangeEvent
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiRatingControl
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.RatingCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A rating / star control — a row of stars on macOS (built from star buttons,
 * since AppKit has no dedicated rating control), a rating control on Windows,
 * a rating box on Linux.
 *
 * A row of `maxRating` stars of which the user lights any number by clicking
 * one; the rating fires [[onRatingChanged]] carrying the new rating. There is
 * no label of its own: [[text]] reports the rating rendered as a string, and
 * writing it parses back and moves the rating (text that is not a number is
 * ignored). The rating is clamped to `0..maxRating` (`0` = unrated).
 *
 * `maxRating` is fixed at creation, so it is carried on the instance rather
 * than read back from the native layer.
 */
final class RatingControl private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long,
    val maxRating: Int
) extends UiRatingControl with DisposableSupport:

  /** Listeners registered against this control, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, RatingChangeEvent => Unit]()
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

  // The control has no label of its own: `text` is the rating rendered as a
  // string, and writing it is a programmatic rating (silent, like every other
  // programmatic write; ignored when the text is not a number).
  override def text: String = rating.toString
  override def text_=(s: String): Unit =
    val parsed =
      try
        Some(java.lang.Integer.parseInt(s.trim))
      catch
        case _: NumberFormatException => None
    parsed.foreach(v => rating = v)

  override def isEnabled: Boolean = bridge.nRatingControlIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nRatingControlSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nRatingControlIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nRatingControlSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nRatingControlGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nRatingControlSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def rating: Int = bridge.nRatingControlGetRating(nativeHandle)
  override def rating_=(r: Int): Unit =
    bridge.nRatingControlSetRating(nativeHandle, r)

  /** Register a rating listener; installs the native callback once. */
  override def onRatingChanged(listener: RatingChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offRatingChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nRatingControlSetRatingChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new RatingCallback:
      // The native layer reports only the new rating; the routing key is this
      // widget, so events cannot cross between rating controls.
      override def onRatingChanged(rating: Int): Unit =
        val evt = RatingChangeEvent(componentId, rating)
        listeners.forEach((_, l) => l(evt))
    bridge.nRatingControlSetRatingChangedCallback(nativeHandle, callback)

object RatingControl:
  /**
   * Create a rating control with `maxRating` stars inside `parent`, using the
   * given frame. The rating starts at 0 (unrated).
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds,
      maxRating: Int = 5
  ): RatingControl =
    val bridge = Ui.nativeBridge
    val handle = bridge.nRatingControlCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height, maxRating
    )
    new RatingControl(handle, bridge, WidgetIds.next(), maxRating)

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 220, 28)