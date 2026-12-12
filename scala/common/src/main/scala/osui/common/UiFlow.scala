package osui.common

/**
 * A flow layout container — a `GtkFlowBox`-style surface on Linux, a manually
 * laid-out view on macOS, a flow panel on Windows.
 *
 * A flow lays its children out in rows: each child is placed after the previous
 * one, and a child that no longer fits the container's width starts a new row
 * beneath it. Every child keeps its own size — the container only positions the
 * children, it never resizes them. [[spacing]] is the gap left between two
 * neighbours, on both axes.
 *
 * Like the other containers here a flow fires no events of its own — laying
 * children out is a layout action, not a user gesture the container reports —
 * and a programmatic write ([[spacing_=`]]) is silent. Re-laying out happens
 * whenever a child is added or removed, the container is resized, or [[spacing_=`]]
 * changes.
 */
trait UiFlow extends UiContainer:
  /**
   * The gap (in points) left between two flowed children, on both axes:
   * horizontally between children on a row and vertically between rows. `0`
   * (the default) packs the children tight.
   */
  def spacing: Int
  def spacing_=(n: Int): Unit
