package osui.examples

import osui.common.BorderRegion
import osui.common.Rectangle
import osui.ui.Border
import osui.ui.Button
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Border layout example — a container that places its children into five named
 * regions around the edges of the container and sizes each region around the
 * child it holds.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.BorderExample"
 * }}}
 *
 * A border places its children into five regions: north (the top edge), south
 * (the bottom edge), east (the right edge), west (the left edge) and centre
 * (the middle). Unlike the flow and grid — which only position their children —
 * a border *sizes* its children: north and south span the full width at the
 * child's own height, east and west take the child's own width at the full
 * height of the band left between north and south, and centre fills whatever is
 * left over.
 *
 * The border fires no events of its own — laying children out is a layout
 * action, not a user gesture — so the event handling here belongs to the buttons
 * it lays out: clicking one reports it through a status label, and a "Wider
 * spacing" button re-lays the border out with a bigger gap so the effect is
 * visible.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards. North is
 * therefore the top edge and south the bottom edge.
 */
object BorderExample:

  private val WindowWidth  = 560
  private val WindowHeight = 520

  def main(args: Array[String]): Unit =
    println("[BorderExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Border Example", WindowWidth, WindowHeight)

      Label.create("Border layout example", window, Rectangle(40, 470, 480, 28))

      // --- the border: a container that places its children in five regions --
      // The border is placed in the window; its bounds are window-relative.
      val border = Border.create(window, Rectangle(40, 180, 480, 260))
      border.spacing = 10

      // A status label reports which button was clicked.
      val status = Label.create("", window, Rectangle(40, 150, 480, 24))

      // One child per region. The edge children's own size is what the region is
      // built around: north / south keep their 40-point height and span the full
      // width, west / east keep their 100-point width and take the band's full
      // height, and centre fills whatever is left over.
      val north = Button.create("North", border, Rectangle(0, 0, 120, 40))
      val south = Button.create("South", border, Rectangle(0, 0, 120, 40))
      val west = Button.create("West", border, Rectangle(0, 0, 100, 120))
      val east = Button.create("East", border, Rectangle(0, 0, 100, 120))
      val centre = Button.create("Centre", border, Rectangle(0, 0, 120, 120))

      north.onAction: _ =>
        status.text = "You clicked the north button"
        println("[BorderExample] clicked north")
      south.onAction: _ =>
        status.text = "You clicked the south button"
        println("[BorderExample] clicked south")
      west.onAction: _ =>
        status.text = "You clicked the west button"
        println("[BorderExample] clicked west")
      east.onAction: _ =>
        status.text = "You clicked the east button"
        println("[BorderExample] clicked east")
      centre.onAction: _ =>
        status.text = "You clicked the centre button"
        println("[BorderExample] clicked centre")

      border.add(north, BorderRegion.North)
      border.add(south, BorderRegion.South)
      border.add(west, BorderRegion.West)
      border.add(east, BorderRegion.East)
      border.add(centre, BorderRegion.Center)

      // --- the controls: event handling that re-lays the border out ----------
      // The border fires no events of its own; this button drives a re-layout by
      // widening the gap between regions, so the effect is visible.
      val widen = Button.create("Wider spacing", window, Rectangle(40, 90, 180, 40))
      widen.onAction: _ =>
        border.spacing = 24
        status.text = "spacing widened to 24 — regions re-sized"
        println("[BorderExample] spacing widened")

      val quit = Button.create("Quit", window, Rectangle(400, 90, 140, 40))
      quit.onAction: _ =>
        println("[BorderExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[BorderExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[BorderExample] window open — click a region's button, widen the " +
          "spacing, or close the window to exit"
      )

    println("[BorderExample] done")