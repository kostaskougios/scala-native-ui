package osui.ui

import osui.common.DialogEvent
import osui.common.Point
import osui.common.Rectangle
import osui.common.Subscription
import osui.common.UiComponent
import osui.common.UiContextMenu
import osui.common.UiDialog
import osui.common.WidgetIds
import osui.macos.DialogCallback
import osui.macos.JniBridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A dialog window — `NSWindow` on macOS, a dialog on Windows, a `GtkDialog` on
 * Linux.
 *
 * A dialog is the interactive counterpart of an [[Alert]]: where an alert is a
 * fixed message with buttons, a dialog is a window the application fills and
 * dismisses itself. It can be shown two ways:
 *   - [[open]] shows it *modelessly* — it appears and the caller keeps going;
 *   - [[exec]] shows it *modally* — it blocks the calling thread until the
 *     dialog is dismissed, then returns the result code.
 *
 * The dismissal is driven by [[dismiss]] with the code the dismissal reports;
 * that code rides [[onDismiss]] and is what [[exec]] returns. [[text]] is the
 * dialog's title, and writing it renames the dialog.
 *
 * A dialog is not enabled or disabled as a whole — that question belongs to the
 * controls inside it — and its geometry is its content area, exactly like a
 * [[Window]]'s, so `Rectangle(x, y, w, h)` round-trips through [[bounds]].
 */
final class Dialog private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiDialog with DisposableSupport:

  /** Listeners registered against this dialog, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, DialogEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)
  private val subCounter = new AtomicLong(0L)

  /** The controls parented into this dialog, in the order they were added. */
  private val kids = scala.collection.mutable.ArrayBuffer.empty[UiComponent]

  // Disposal cascades down the tree: the dialog's controls go first, then the
  // dialog's own native object — releasing the parent first would leave the
  // children's views pointing at a released superview.
  override def dispose(): Unit =
    Dialog.untrack(this)
    kids.synchronized(kids.foreach(_.dispose()))
    super.dispose()

  override def id: Long = componentId

  // --- containment ------------------------------------------------------------
  // A dialog is a container: the controls of the interaction it frames are
  // parented into its content area (the native layer attaches them to the
  // window's content view), tracked here so disposal releases them first.
  override def children: Seq[UiComponent] = kids.synchronized(kids.toSeq)

  override def add(child: UiComponent): Unit = kids.synchronized:
    if !kids.contains(child) then kids += child

  override def remove(child: UiComponent): Unit = kids.synchronized:
    val idx = kids.indexOf(child)
    if idx >= 0 then kids.remove(idx)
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

  // A dialog's "text" *is* its title. A dialog is not enabled or disabled as a
  // whole — that question belongs to the controls inside it.
  override def text: String = title
  override def text_=(s: String): Unit = title = s
  override def isEnabled: Boolean = true
  override def setEnabled(enabled: Boolean): Unit = ()

  override def title: String = bridge.nDialogTitle(nativeHandle)
  override def title_=(s: String): Unit = bridge.nDialogSetTitle(nativeHandle, s)

  /** Show the dialog modelessly; the caller keeps going. */
  override def open(): Unit = bridge.nDialogOpen(nativeHandle)

  /**
   * Run the dialog modally, blocking the calling thread until the dialog is
   * dismissed, then return the result code the dismissal reported. The same
   * code arrives on [[onDismiss]].
   *
   * A modal session blocks the thread that entered it, so the dialog can only
   * be dismissed from elsewhere (another thread calling [[dismiss]]); the
   * dialog has no buttons of its own.
   */
  override def exec(): Int = bridge.nDialogExec(nativeHandle)

  /** Dismiss the dialog with `code`, firing [[onDismiss]]. */
  override def dismiss(code: Int): Unit = bridge.nDialogDismiss(nativeHandle, code)

  override def isVisible: Boolean = bridge.nDialogIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nDialogSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nDialogGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nDialogSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  /** Register a dismiss listener; installs the native callback once. */
  override def onDismiss(listener: DialogEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offDismiss(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nDialogSetDismissCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new DialogCallback:
      // The native layer reports the dismissal code; the routing key is this
      // widget, so events cannot cross between dialogs.
      override def onDialogDismissed(code: Int): Unit =
        val evt = DialogEvent(componentId, code)
        listeners.forEach((_, l) => l(evt))
    bridge.nDialogSetDismissCallback(nativeHandle, callback)

object Dialog:
  private val instances = scala.collection.mutable.LinkedHashMap.empty[Long, Dialog]

  private[osui] def closeAllForTests(): Unit =
    val dialogs = instances.synchronized:
      val result = instances.values.toSeq
      instances.clear()
      result
    dialogs.foreach: dialog =>
      dialog.setVisible(false)
      dialog.dispose()

  private[ui] def untrack(dialog: Dialog): Unit =
    instances.synchronized(instances.remove(dialog.id))

  /**
   * Create a dialog of the given size.
   *
   * `at` defaults to `null`, which places the dialog at the screen's
   * bottom-left corner (AppKit's origin); pass an explicit point to place it
   * elsewhere. Unlike a [[Window]], opening a dialog does not re-centre it:
   * the dialog's position is the geometry it was created with.
   */
  def create(title: String, width: Int, height: Int, at: Point = null): Dialog =
    val bridge = Ui.nativeBridge
    val (x, y) = if at == null then (0, 0) else (at.x, at.y)
    val handle = bridge.nDialogCreate(title, x, y, width, height)
    val dialog = new Dialog(handle, bridge, WidgetIds.next())
    instances.synchronized(instances.update(dialog.id, dialog))
    dialog