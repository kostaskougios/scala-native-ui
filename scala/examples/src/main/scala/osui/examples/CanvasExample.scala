package osui.examples

import osui.common.CanvasCommand
import osui.common.Rectangle
import osui.common.Rgb
import osui.ui.Button
import osui.ui.Canvas
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Custom drawing surface example — a small bar chart painted on a canvas, with
 * a live scene switcher, showing the canvas's distinctive behaviour: the app
 * supplies a sequence of drawing commands (lines, rectangles and ovals, each
 * with a colour), the toolkit paints them, and the command list round-trips
 * exactly.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.CanvasExample"
 * }}}
 *
 * A canvas carries no events of its own — it is a pure display surface, like a
 * label — so the example's interactivity comes from the buttons that replace
 * the command list; a programmatic write ([[commands_=`]]) is silent, like
 * every other widget's programmatic write.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a canvas from a sequence of drawing commands.
 * 2. Every shape kind: stroked lines, filled and stroked rectangles, a filled
 *    oval.
 * 3. Replacing the drawing programmatically (`commands = ...`): silent, and the
 *    surface repaints with the new commands.
 * 4. The exact command round-trip (the encoded bytes are kept verbatim).
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards — the
 * chart's bars rise from the x-axis at `y = 40`.
 */
object CanvasExample:

  private val WindowWidth  = 520
  private val WindowHeight = 520

  // The chart scene: axes as stroked lines, bars as filled rectangles, a trend
  // line and a marker oval over the bars.
  private val ChartScene: Seq[CanvasCommand] = Seq(
    // Axes.
    CanvasCommand.Line(40.0, 40.0, 480.0, 40.0, Rgb.Black),
    CanvasCommand.Line(40.0, 40.0, 40.0, 480.0, Rgb.Black),
    // Bars.
    CanvasCommand.Rect(70.0, 40.0, 70.0, 120.0, Rgb(0.2, 0.5, 0.85), filled = true),
    CanvasCommand.Rect(170.0, 40.0, 70.0, 220.0, Rgb(0.2, 0.5, 0.85), filled = true),
    CanvasCommand.Rect(270.0, 40.0, 70.0, 170.0, Rgb(0.2, 0.5, 0.85), filled = true),
    CanvasCommand.Rect(370.0, 40.0, 70.0, 300.0, Rgb(0.2, 0.5, 0.85), filled = true),
    // Trend line over the bars.
    CanvasCommand.Line(105.0, 160.0, 405.0, 340.0, Rgb.Red),
    // Marker oval at the trend line's end.
    CanvasCommand.Oval(390.0, 330.0, 30.0, 30.0, Rgb.Red, filled = true)
  )

  // The blank scene: just the axes, stroked outlines instead of filled bars.
  private val AxesScene: Seq[CanvasCommand] = Seq(
    CanvasCommand.Line(40.0, 40.0, 480.0, 40.0, Rgb.Black),
    CanvasCommand.Line(40.0, 40.0, 40.0, 480.0, Rgb.Black),
    CanvasCommand.Rect(70.0, 40.0, 70.0, 120.0, Rgb.Gray, filled = false),
    CanvasCommand.Rect(170.0, 40.0, 70.0, 220.0, Rgb.Gray, filled = false),
    CanvasCommand.Rect(270.0, 40.0, 70.0, 170.0, Rgb.Gray, filled = false),
    CanvasCommand.Rect(370.0, 40.0, 70.0, 300.0, Rgb.Gray, filled = false)
  )

  def main(args: Array[String]): Unit =
    println("[CanvasExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Canvas Example", WindowWidth, WindowHeight)

      Label.create("Custom drawing surface example", window, Rectangle(40, 470, 440, 28))

      // --- the canvas itself ---------------------------------------------------
      // The chart starts painted; its command list round-trips exactly, so the
      // app always sees back the shapes it set.
      val canvas = Canvas.create(ChartScene, window, Rectangle(20, 60, 480, 400))

      // --- scene switcher: replacing the drawing is silent ----------------------
      val showAxes = Button.create("Show axes", window, Rectangle(40, 16, 140, 36))
      showAxes.onAction: _ =>
        canvas.commands = AxesScene
        println("[CanvasExample] switched to the axes scene (silent write)")

      val showChart = Button.create("Show chart", window, Rectangle(200, 16, 140, 36))
      showChart.onAction: _ =>
        canvas.commands = ChartScene
        println("[CanvasExample] switched back to the chart scene (silent write)")

      val quit = Button.create("Quit", window, Rectangle(360, 16, 120, 36))
      quit.onAction: _ =>
        println("[CanvasExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[CanvasExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[CanvasExample] window open — switch scenes with the buttons, " +
          "or close the window to exit"
      )

    println("[CanvasExample] done")