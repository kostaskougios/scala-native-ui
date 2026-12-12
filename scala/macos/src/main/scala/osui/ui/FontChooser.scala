package osui.ui

import osui.common.Font
import osui.common.FontChangeEvent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiFontChooser
import osui.common.WidgetIds
import osui.macos.FontCallback
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A font chooser — the font panel on macOS, a `ChooseFont` dialog on Windows,
 * a `GtkFontButton` / `GtkFontChooserDialog` on Linux.
 *
 * A font chooser holds a [[Font]] (a family and a point size) and lets the user
 * change it. The change fires [[onFontChanged]] carrying both the font it
 * replaced and the new one; the native layer routes the change through the
 * control's real change path and this class fans that single native callback
 * out to every registered listener. [[showChooser]] opens the toolkit's font
 * chooser.
 *
 * [[text]] reports the font as `"<family> <size>"`, and writing it parses back
 * and replaces the font.
 */
final class FontChooser private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiFontChooser with DisposableSupport:

  /** Listeners registered against this chooser, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, FontChangeEvent => Unit]()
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

  // A font chooser has no label of its own: `text` is the font rendered as
  // "<family> <size>", and writing it is a programmatic change of the font
  // (silent, like every other programmatic write; ignored when the text is not
  // a font).
  override def text: String = s"${font.family} ${font.size}"
  override def text_=(s: String): Unit =
    FontChooser.parse(s.trim).foreach(f => font = f)

  override def isEnabled: Boolean = bridge.nFontChooserIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nFontChooserSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nFontChooserIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nFontChooserSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nFontChooserGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nFontChooserSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def font: Font =
    Font(bridge.nFontChooserGetFamily(nativeHandle), bridge.nFontChooserGetFontSize(nativeHandle))
  override def font_=(f: Font): Unit =
    bridge.nFontChooserSetFamily(nativeHandle, f.family)
    bridge.nFontChooserSetFontSize(nativeHandle, f.size)

  override def showChooser(): Unit =
    bridge.nFontChooserShowChooser(nativeHandle)

  /** Register a font-change listener; installs the native callback once. */
  override def onFontChanged(listener: FontChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offFontChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nFontChooserSetFontChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new FontCallback:
      // The native layer reports both fonts; the routing key is this widget, so
      // events cannot cross between choosers.
      override def onFontChanged(
          oldFamily: String,
          oldSize: Double,
          newFamily: String,
          newSize: Double
      ): Unit =
        val evt = FontChangeEvent(
          componentId,
          Font(oldFamily, oldSize),
          Font(newFamily, newSize)
        )
        listeners.forEach((_, l) => l(evt))
    bridge.nFontChooserSetFontChangedCallback(nativeHandle, callback)

object FontChooser:
  /**
   * Create a font chooser inside `parent`, using the given frame. The chooser
   * starts with the application's current font; set [[UiFontChooser.font_=`]]
   * to replace it, or [[UiFontChooser.showChooser]] to let the user pick one.
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): FontChooser =
    val bridge = Ui.nativeBridge
    val handle = bridge.nFontChooserCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new FontChooser(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 200, 28)

  /**
   * Parse `"<family> <size>"` back into a [[Font]]. The family is everything
   * before the last space (so families may contain spaces); `None` when the
   * text carries no family or no numeric size.
   */
  private def parse(s: String): Option[Font] =
    val lastSpace = s.lastIndexOf(' ')
    if lastSpace <= 0 then None
    else
      val family = s.substring(0, lastSpace)
      try
        Some(Font(family, java.lang.Double.parseDouble(s.substring(lastSpace + 1))))
      catch
        case _: NumberFormatException => None