package osui.ui

import osui.common.Rectangle
import osui.common.SelectionChangeEvent
import osui.common.Subscription
import osui.common.UiContainer
import osui.common.UiContextMenu
import osui.common.UiTable
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.SelectionCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A table / grid — a multi-column `NSTableView` on macOS, a `SysListView32`
 * in report mode on Windows, a `GtkTreeView` with columns on Linux.
 *
 * The table is the list box's foundation generalized to several columns: the
 * whole grid is always visible, the user scrolls to a row and picks it, and
 * the pick fires [[onSelectionChanged]]. [[columns]] are the header titles and
 * [[rows]] the grid of cell values; a row may hold fewer cells than there are
 * columns (the missing cells render blank).
 *
 * There is no typed value: [[text]] reports the selected row's cells joined
 * with `" | "` (empty when nothing is selected), and writing it selects the
 * first row whose joined cells match.
 *
 * The native layer routes the pick through the table's real delegate and
 * echoes the same native handle; this class fans that single native callback
 * out to every registered listener.
 */
final class Table private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long
) extends UiTable with DisposableSupport:

  /** Listeners registered against this table, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, SelectionChangeEvent => Unit]()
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

  // A table has no field value of its own: `text` is the selected row's cells
  // joined with " | ", and writing it is a programmatic selection of the first
  // matching row (silent, like every other programmatic write; ignored when
  // nothing matches).
  override def text: String = selectedRow.map(_.mkString(" | ")).getOrElse("")
  override def text_=(s: String): Unit =
    val index = rows.indexWhere(_.mkString(" | ") == s)
    if index >= 0 then selectedIndex = index

  override def isEnabled: Boolean = bridge.nTableIsEnabled(nativeHandle)
  override def setEnabled(enabled: Boolean): Unit =
    bridge.nTableSetEnabled(nativeHandle, enabled)

  override def isVisible: Boolean = bridge.nTableIsVisible(nativeHandle)
  override def setVisible(visible: Boolean): Unit =
    bridge.nTableSetVisible(nativeHandle, visible)

  override def bounds: Rectangle =
    val buf = Array.fill(4)(0)
    bridge.nTableGetBounds(nativeHandle, buf)
    Rectangle(buf(0), buf(1), buf(2), buf(3))
  override def setBounds(r: Rectangle): Unit =
    bridge.nTableSetBounds(nativeHandle, r.x, r.y, r.width, r.height)

  override def columns: Seq[String] = bridge.nTableGetColumns(nativeHandle).toSeq
  override def setColumns(columns: Seq[String]): Unit =
    bridge.nTableSetColumns(nativeHandle, columns.toArray)

  override def rows: Seq[Seq[String]] =
    bridge.nTableGetRows(nativeHandle).map(_.toSeq).toSeq
  override def setRows(rows: Seq[Seq[String]]): Unit =
    bridge.nTableSetRows(nativeHandle, rows.map(_.toArray).toArray)

  override def selectedIndex: Int = bridge.nTableGetSelectedIndex(nativeHandle)
  override def selectedIndex_=(index: Int): Unit =
    bridge.nTableSetSelectedIndex(nativeHandle, index)

  override def selectedRow: Option[Seq[String]] =
    val index = selectedIndex
    if index >= 0 then Some(rows.apply(index)) else None

  /** Register a selection listener; installs the native callback once. */
  override def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /** Remove a listener and detach from native when none remain. */
  override def offSelectionChanged(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then bridge.nTableSetSelectionChangedCallback(nativeHandle, null)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new SelectionCallback:
      // The native layer reports only the new index; the routing key is this
      // widget, so events cannot cross between tables.
      override def onSelectionChanged(selectedIndex: Int): Unit =
        val evt = SelectionChangeEvent(componentId, selectedIndex)
        listeners.forEach((_, l) => l(evt))
    bridge.nTableSetSelectionChangedCallback(nativeHandle, callback)

object Table:
  /**
    * Create a table inside `parent`, using the given frame.
    *
    * @param columns the column headers, in order
    * @param rows the grid of cell values, one sequence per row
    */
  def create(
      columns: Seq[String],
      rows: Seq[Seq[String]],
      parent: UiContainer,
      bounds: Rectangle = DefaultBounds
  ): Table =
    val bridge = Ui.nativeBridge
    val handle = bridge.nTableCreate(
      parent.nativeHandle, bounds.x, bounds.y, bounds.width, bounds.height
    )
    val table = new Table(handle, bridge, WidgetIds.next())
    table.setColumns(columns)
    table.setRows(rows)
    table

  /** Default frame used by [[create]] when none is supplied. */
  val DefaultBounds: Rectangle = Rectangle(20, 20, 260, 200)