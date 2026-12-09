package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Grid
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Grid layout example — a container that arranges its children in a fixed
 * number of uniform columns.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.GridExample"
 * }}}
 *
 * A grid is a container that arranges its children in a fixed number of
 * columns, row by row. The cells are uniform — each is as large as the largest
 * child — and every child keeps its own size, placed at the top-left of its
 * cell; the grid only positions the children, it never resizes them.
 *
 * The grid fires no events of its own — laying children out is a layout action,
 * not a user gesture — so the event handling here belongs to the buttons the
 * grid arranges: clicking one reports it through a status label, and a "4
 * columns" button re-lays the grid out with more columns so the re-arrangement
 * is visible.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards. The
 * children's bounds are relative to the grid, so they are laid out in the
 * grid's own coordinate space.
 */
object GridExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[GridExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Grid Example", WindowWidth, WindowHeight)

      Label.create("Grid layout example", window, Rectangle(40, 430, 480, 28))

      // --- the grid: a container that arranges its children in columns ------
      // The grid is placed in the window; its bounds are window-relative.
      val grid = Grid.create(window, Rectangle(40, 240, 480, 170))
      grid.columns = 3
      grid.spacing = 8

      // A status label reports which button was clicked.
      val status = Label.create("", window, Rectangle(40, 200, 480, 24))

      // Each child keeps its own size (100x40); the grid arranges them in a
      // fixed number of uniform columns. With 3 columns, six children fill two
      // rows of three.
      (1 to 6).foreach: i =>
        val b = Button.create(s"Button $i", grid, Rectangle(0, 0, 100, 40))
        b.onAction: _ =>
          status.text = s"You clicked button $i"
          println(s"[GridExample] clicked button $i")
        grid.add(b)

      // --- the controls: event handling that re-lays the grid out -----------
      // The grid fires no events of its own; this button drives a re-layout by
      // adding a column, so the re-arrangement is visible.
      val recolumn = Button.create("4 columns", window, Rectangle(40, 150, 180, 40))
      recolumn.onAction: _ =>
        grid.columns = 4
        status.text = "4 columns — children re-arranged"
        println("[GridExample] columns set to 4")

      val quit = Button.create("Quit", window, Rectangle(400, 150, 140, 40))
      quit.onAction: _ =>
        println("[GridExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[GridExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[GridExample] window open — click a button, change the columns, " +
          "or close the window to exit"
      )

    println("[GridExample] done")