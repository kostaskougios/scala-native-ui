package osui.ui

import osui.common.FileChosenEvent
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiFileChooser
import osui.common.WidgetIds
import osui.macos.FileCallback
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A file chooser — the open/save panels on macOS, a `GetOpenFileName` dialog on
 * Windows, a `GtkFileChooserDialog` on Linux.
 *
 * A file chooser lets the user pick a file. The pick fires [[onFileChosen]]
 * carrying the picked file's path; the native layer routes the pick through the
 * control's real change path and this class fans that single native callback
 * out to every registered listener. [[showChooser]] opens the toolkit's file
 * chooser.
 *
 * [[text]] reports the path, and writing it replaces the path.
 */
final class FileChooser private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiFileChooser with DisposableSupport:

  /** Listeners registered against this chooser, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, FileChosenEvent => Unit]()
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

  // A file chooser has no label of its own: `text` is the picked path, and
  // writing it is a programmatic change of the path (silent, like every other
  // programmatic write).
  override def text: String = path
  override def text_=(s: String): Unit = path = s

  override def isEnabled: Boolean = bridge.nFileChooserIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nFileChooserSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nFileChooserIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nFileChooserSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nFileChooserGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nFileChooserSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def path: String = bridge.nFileChooserGetPath(nativeHandle)
  override def path_=(p: String): Unit =
    bridge.nFileChooserSetPath(nativeHandle, p)

  override def showChooser(): Unit =
    bridge.nFileChooserShowChooser(nativeHandle)

  /** Register a file-chosen listener; installs the native callback once. */
  override def onFileChosen(listener: FileChosenEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offFileChosen(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nFileChooserSetFileChosenCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new FileCallback:
      // The native layer reports the picked path; the routing key is this
      // widget, so events cannot cross between choosers.
      override def onFileChosen(path: String): Unit =
        val evt = FileChosenEvent(componentId, path)
        listeners.forEach((_, l) => l(evt))
    bridge.nFileChooserSetFileChosenCallback(nativeHandle, callback)

object FileChooser:
  /**
   * Create a file chooser inside `parent`, using the given frame. The chooser
   * starts with nothing picked; set [[UiFileChooser.path_=`]] to replace the
   * path, or [[UiFileChooser.showChooser]] to let the user pick one.
   */
  def create(
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): FileChooser =
    val bridge = Ui.nativeBridge
    val handle = bridge.nFileChooserCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    new FileChooser(handle, bridge, WidgetIds.next())

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 200, 28)