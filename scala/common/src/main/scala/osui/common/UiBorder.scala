package osui.common

/**
 * A border layout container — a manually laid-out view on macOS, a border panel
 * on Windows, a `GtkBox`-composed border on Linux.
 *
 * A border places its children into five named regions around the edges of the
 * container: [[BorderRegion.North]] (the top edge), [[BorderRegion.South]] (the
 * bottom edge), [[BorderRegion.East]] (the right edge), [[BorderRegion.West]]
 * (the left edge) and [[BorderRegion.Center]] (the middle). Each region holds
 * at most one child: adding a child to a region that already holds one removes
 * the child already there.
 *
 * The regions size themselves around the children they hold — north and south
 * span the full width at the child's own height, east and west take the child's
 * own width at the full height of the band left between north and south, and
 * centre fills whatever is left over. [[spacing]] is the gap left between two
 * adjacent regions, on both axes.
 *
 * Unlike the flow and grid containers — which only position their children and
 * never resize them — a border *sizes* its children to the region they occupy:
 * that is the point of a border layout. A child's own size (the bounds it was
 * given when it was added) is the size its region is built around.
 *
 * Like the other containers here a border fires no events of its own — laying
 * children out is a layout action, not a user gesture the container reports —
 * and a programmatic write ([[spacing_=`]]) is silent. Re-laying out happens
 * whenever a child is added or removed, the container is resized, or
 * [[spacing_=`]] changes.
 */
trait UiBorder extends UiContainer:
  /**
   * The gap (in points) left between two adjacent regions, on both axes:
   * vertically between north and the middle band and between the middle band
   * and south, and horizontally between west / east and the centre column. `0`
   * (the default) packs the regions tight.
   */
  def spacing: Int
  def spacing_=(n: Int): Unit

  /**
   * Adopt `child` into `region`, re-laying the container out. A region holds at
   * most one child: adding a child to a region that already holds one removes
   * the child already there. Adopting a child that is already this container's
   * child — in another region — moves it.
   */
  def add(child: UiComponent, region: BorderRegion): Unit

  /** The region `child` occupies, if `child` is this container's child. */
  def regionOf(child: UiComponent): Option[BorderRegion]

  /** The regionless [[UiContainer.add]] places a child into the centre. */
  override def add(child: UiComponent): Unit = add(child, BorderRegion.Center)
