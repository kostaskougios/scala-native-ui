package osui.common

/**
 * A table / grid — a multi-column `NSTableView` on macOS, a `SysListView32`
 * in report mode on Windows, a `GtkTreeView` with columns on Linux.
 *
 * The table is the list box's foundation generalized to several columns: the
 * user scrolls to a row and picks it, and the pick fires
 * [[onSelectionChanged]]. [[columns]] are the header titles and [[rows]] the
 * grid of cell values (one value per column; rows may be ragged, and the
 * cells render blanks for what a row does not hold).
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setColumns]] / [[setRows]] / [[UiComponent.text_=`]])
 * is silent: only a user-driven pick reports an event. Replacing the grid with
 * [[setRows]] clears the selection; replacing only the headers with
 * [[setColumns]] keeps it (the rows — and their indices — are untouched).
 * [[UiComponent.text]] reports the selected row's cells joined with `" | "`,
 * and writing it selects the first row whose joined cells match.
 */
trait UiTable extends UiComponent:
  /** The column headers, in order. */
  def columns: Seq[String]
  def setColumns(columns: Seq[String]): Unit

  /** The grid's rows: each row is the sequence of cell values, one per column. */
  def rows: Seq[Seq[String]]
  def setRows(rows: Seq[Seq[String]]): Unit

  /** The index of the currently selected row, or -1 when none is selected. */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The cells of the currently selected row, if any. */
  def selectedRow: Option[Seq[String]]

  /**
    * Register a listener fired when the user changes the selection, carrying
    * the index of the newly selected row. Returns a de-registration token.
    */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit
