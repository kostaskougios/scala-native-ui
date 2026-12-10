package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Mouse
import osui.ui.Ui
import osui.ui.Window

/**
 * Mouse example — a component that reports pointer gestures (press, release,
 * move, drag) and drops, showing mouse-event handling without any focus
 * machinery.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.MouseExample"
 * }}}
 *
 * Unlike a keyboard, a mouse needs no focus: the pointer acts on whichever
 * component is under it, so real gestures reach the surface as soon as the
 * window is open — move the pointer over it, click, click twice (the press
 * carries the click count), and drag with a button held. Drag-and-drop is the
 * pointer input's other half: a drop of a string (drag selected text from
 * another app onto the surface) reports the payload's text; the "Simulate
 * drop" button demonstrates the same path without a real drag.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a mouse component and its four gesture listeners.
 * 2. Each gesture event carrying the point local to the widget, the button,
 *    the click count and the held modifier keys.
 * 3. A drag-and-drop listener reporting the dropped payload's text.
 * 4. Why the gesture listeners can update the status line directly (real
 *    mouse events fire on the UI thread, the run-loop thread).
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object MouseExample:

  private val WindowWidth  = 480
  private val WindowHeight = 360

  def main(args: Array[String]): Unit =
    println("[MouseExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Mouse Example", WindowWidth, WindowHeight)

      Label.create("Mouse example", window, Rectangle(40, 300, 400, 28))

      // --- the mouse surface: a region that reports pointer gestures ---------
      val mouse = Mouse.create(window, Rectangle(40, 120, 400, 160))

      // --- status line, updated by the gesture listeners ----------------------
      val status = Label.create(
        "status: move / click / drag over the surface",
        window, Rectangle(40, 70, 400, 24)
      )

      // Press: for real mouse events this fires on the UI thread (the
      // run-loop thread), so the status update below is safe here. A
      // double-click arrives as two presses; the second carries click count 2.
      mouse.onMousePress: e =>
        status.text = f"press: ${e.button} at (${e.x}%.0f, ${e.y}%.0f), clicks=${e.clickCount}"
        println(s"[MouseExample] press ${e.button} at (${e.x}, ${e.y}) clicks=${e.clickCount}")

      // Release: a separate listener. A click is a press followed by a release.
      mouse.onMouseRelease: e =>
        status.text = f"release: ${e.button} at (${e.x}%.0f, ${e.y}%.0f)"
        println(s"[MouseExample] release ${e.button} at (${e.x}, ${e.y})")

      // Move: fires at pointer rate, so it only updates the status line (a
      // println per move would drown the console).
      mouse.onMouseMove: e =>
        status.text = f"move: (${e.x}%.0f, ${e.y}%.0f)"

      // Drag: the pointer moves with a button held — a press followed by moves.
      mouse.onMouseDrag: e =>
        status.text = f"drag: ${e.button} at (${e.x}%.0f, ${e.y}%.0f)"
        println(s"[MouseExample] drag ${e.button} at (${e.x}, ${e.y})")

      // Drop: the pointer input's other half. A real drop needs a drag source
      // — drag selected text from another app onto the surface — and the
      // payload's text is reported here.
      mouse.onDragDrop: e =>
        status.text = s"drop: '${e.data}'"
        println(s"[MouseExample] drop '${e.data}'")

      // --- demonstrate the drop path without a real drag ----------------------
      val simulateDrop = Button.create("Simulate drop", window, Rectangle(180, 20, 120, 30))
      simulateDrop.onAction: _ =>
        // The same path a real drop takes, driven without a drag source.
        Ui.simulateDrop(mouse, "simulated payload")

      // --- quit ----------------------------------------------------------------
      val quit = Button.create("Quit", window, Rectangle(340, 60, 100, 40))
      quit.onAction: _ =>
        println("[MouseExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[MouseExample] window closed")
        Ui.requestStop()

      window.open()

      println(
        "[MouseExample] window open — move / click / drag over the surface, " +
          "drag text onto it (or press 'Simulate drop'), or close to exit"
      )

    println("[MouseExample] done")