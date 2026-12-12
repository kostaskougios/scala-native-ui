package osui.ui

import osui.common.ColorChangeEvent
import osui.common.Rectangle
import osui.common.Rgb
import osui.common.Subscription
import osui.common.UiColorWell
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.WidgetIds
import osui.macos.ColorCallback
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A colour well / colour chooser — `NSColorWell` on macOS, a `ChooseColor`
 * dialog on Windows, a `GtkColorButton` on Linux.
 *
 * A colour well shows the colour it holds and lets the user change it; the
 * change fires [[onColorChanged]] carrying both the colour it replaced and the
 * new one. The native layer routes the change through the control's real action
 * path and this class fans that single native callback out to every registered
 * listener.
 *
 * The colour is an [[Rgb]]: red, green, blue and alpha components, each in the
 * `0.0`–`1.0` range. [[text]] reports the colour as a hex string, and writing it
 * parses back and replaces the colour.
 */
final class ColorWell private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiColorWell with DisposableSupport:

  /** Listeners registered against this well, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, ColorChangeEvent => Unit]()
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

  // A colour well has no label of its own: `text` is the colour rendered as a
  // hex string, and writing it is a programmatic change of the colour (silent,
  // like every other programmatic write; ignored when the text is not a colour).
  override def text: String = ColorWell.toHex(color)
  override def text_=(s: String): Unit =
    ColorWell.fromHex(s.trim).foreach(c => color = c)

  override def isEnabled: Boolean = bridge.nColorWellIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nColorWellSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nColorWellIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nColorWellSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nColorWellGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nColorWellSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def color: Rgb =
    val buf = Array.fill(4)(0.0)
    bridge.nColorWellGetColor(nativeHandle, buf)
    ColorWell.toRgb(buf)
  override def color_=(c: Rgb): Unit =
    bridge.nColorWellSetColor(nativeHandle, c.red, c.green, c.blue, c.alpha)

  /** Register a colour-change listener; installs the native callback once. */
  override def onColorChanged(listener: ColorChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offColorChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nColorWellSetColorChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new ColorCallback:
      // The native layer reports both colours; the routing key is this widget,
      // so events cannot cross between wells.
      override def onColorChanged(oldColor: Array[Double], newColor: Array[Double]): Unit =
        val evt = ColorChangeEvent(
          componentId,
          ColorWell.toRgb(oldColor),
          ColorWell.toRgb(newColor)
        )
        listeners.forEach((_, l) => l(evt))
    bridge.nColorWellSetColorChangedCallback(nativeHandle, callback)

object ColorWell:
  /**
   * Create a colour well inside `parent`, using the given frame. The well holds
   * the toolkit's default colour; set [[UiColorWell.color_=`]] to replace it.
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): ColorWell =
    val bridge = Ui.nativeBridge
    val handle = bridge.nColorWellCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new ColorWell(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 40, 24)

  /** Decode the native 4-component array into an [[Rgb]]. */
  private def toRgb(c: Array[Double]): Rgb = Rgb(c(0), c(1), c(2), c(3))

  /** Render a colour as `#RRGGBBAA` (8-bit sRGB components). */
  private def toHex(c: Rgb): String =
    f"#${toByte(c.red)}%02X${toByte(c.green)}%02X${toByte(c.blue)}%02X${toByte(c.alpha)}%02X"

  /** Parse `#RRGGBBAA` / `#RRGGBB` back into a colour; `None` when malformed. */
  private def fromHex(s: String): Option[Rgb] =
    val body = if s.startsWith("#") then s.substring(1) else s
    if body.length != 6 && body.length != 8 then None
    else
      try
        def component(from: Int): Int =
          java.lang.Integer.parseInt(body.substring(from, from + 2), 16)
        val r = component(0)
        val g = component(2)
        val b = component(4)
        val a = if body.length == 8 then component(6) else 255
        Some(Rgb(r / 255.0, g / 255.0, b / 255.0, a / 255.0))
      catch
        case _: NumberFormatException => None

  /** Clamp a `0.0`–`1.0` component to the nearest `0`–`255` byte. */
  private def toByte(v: Double): Int =
    val rounded = math.rint(v * 255.0).toInt
    math.max(0, math.min(255, rounded))