package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Flow
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Flow layout example — a container that lays its children out in rows,
 * wrapping a child that no longer fits the container's width onto a new row.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.FlowExample"
 * }}}
 *
 * A flow is a container that flows its children into rows. Every child keeps its
 * own size — the flow only positions the children, it never resizes them. A
 * child that no longer fits the container's width starts a new row beneath it.
 *
 * The flow fires no events of its own — laying children out is a layout action,
 * not a user gesture — so the event handling here belongs to the buttons the
 * flow lays out: clicking one reports it through a status label, and a "Wider
 * spacing" button re-lays the flow out with a bigger gap so the re-wrap is
 * visible.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards. The
 * children's bounds are relative to the flow, so they are laid out in the
 * flow's own coordinate space.
 */
object FlowExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[FlowExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Flow Example", WindowWidth, WindowHeight)

      Label.create("Flow layout example", window, Rectangle(40, 430, 480, 28))

      // --- the flow: a container that flows its children into rows ----------
      // The flow is placed in the window; its bounds are window-relative.
      val flow = Flow.create(window, Rectangle(40, 240, 480, 170))
      flow.spacing = 10

      // A status label reports which button was clicked.
      val status = Label.create("", window, Rectangle(40, 200, 480, 24))

      // Each child keeps its own size (100x40); the flow positions them in
      // rows, wrapping a child that no longer fits the flow's width. With a
      // 480-wide flow and a 10-point gap, four children fit on the first row
      // and the last two wrap onto a second row.
      (1 to 6).foreach: i =>
        val b = Button.create(s"Button $i", flow, Rectangle(0, 0, 100, 40))
        b.onAction: _ =>
          status.text = s"You clicked button $i"
          println(s"[FlowExample] clicked button $i")
        flow.add(b)

      // --- the controls: event handling that re-lays the flow out -----------
      // The flow fires no events of its own; this button drives a re-layout by
      // widening the gap, so the re-wrap is visible.
      val widen = Button.create("Wider spacing", window, Rectangle(40, 150, 180, 40))
      widen.onAction: _ =>
        flow.spacing = 24
        status.text = "spacing widened to 24 — rows re-wrapped"
        println("[FlowExample] spacing widened")

      val quit = Button.create("Quit", window, Rectangle(400, 150, 140, 40))
      quit.onAction: _ =>
        println("[FlowExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[FlowExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[FlowExample] window open — click a button, widen the spacing, " +
          "or close the window to exit"
      )

    println("[FlowExample] done")