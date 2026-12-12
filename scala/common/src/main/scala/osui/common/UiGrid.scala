package osui.common

/**
 * A grid layout container — a `GtkGrid`-style surface on Linux, a manually
 * laid-out view on macOS, a grid panel on Windows.
 *
 * A grid arranges its children in a fixed number of [[columns]], row by row:
 * the first [[columns]] children fill the first row, the next [[columns]] the
 * second, and so on. The cells are uniform — each is as large as the largest
 * child — and every child keeps its own size, placed at the top-left of its
 * cell; the container only positions the children, it never resizes them.
 * [[spacing]] is the gap left between two cells, on both axes.
 *
 * Like the other containers here a grid fires no events of its own — laying
 * children out is a layout action, not a user gesture the container reports —
 * and a programmatic write ([[columns_=`]] / [[spacing_=`]]) is silent.
 * Re-laying out happens whenever a child is added or removed, the container is
 * resized, or [[columns_=`]] / [[spacing_=`]] change.
 */
trait UiGrid extends UiContainer:
  /**
   * The number of columns children are arranged into. A write outside
   * `1..maxValue` is clamped to at least `1` — a grid with no columns has
   * nowhere to put a child.
   */
  def columns: Int
  def columns_=(n: Int): Unit

  /**
   * The gap (in points) left between two grid cells, on both axes:
   * horizontally between cells in a row and vertically between rows. `0`
   * (the default) packs the cells tight.
   */
  def spacing: Int
  def spacing_=(n: Int): Unit
