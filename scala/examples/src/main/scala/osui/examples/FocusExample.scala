package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Focus
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Focus example — a focusable component that reports keyboard focus gained and
 * lost, showing focus-event handling.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.FocusExample"
 * }}}
 *
 * A focus component is a focus target, not a display: it has no text of its
 * own. Keyboard focus decides which component receives key events — a
 * component gains focus when it becomes the window's first responder and loses
 * it when that changes. Real focus changes reach the component when the user
 * clicks it or tabs to it; this example also drives them programmatically with
 * a toggle button so the events are self-demonstrating.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a focus component.
 * 2. The focus-gained / focus-lost events, each carrying the component id and
 *    the focused flag.
 * 3. Moving first responder programmatically (give / take focus) with the
 *    window's focusView, the real AppKit first-responder path.
 * 4. Why the focus listeners can update the status line directly (real focus
 *    events fire on the UI thread, the run-loop thread).
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object FocusExample:

  private val WindowWidth  = 480
  private val WindowHeight = 360

  def main(args: Array[String]): Unit =
    println("[FocusExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Focus Example", WindowWidth, WindowHeight)

      Label.create("Focus example", window, Rectangle(40, 300, 400, 28))

      // --- the focus component itself: a focus target, not a display ----------
      val focus = Focus.create(window, Rectangle(40, 210, 400, 60))

      // --- status line, updated by the focus listeners ------------------------
      val status = Label.create("status: focus idle", window, Rectangle(40, 160, 400, 24))

      // Focus gained: for real focus events this fires on the UI thread (the
      // run-loop thread), so the status update below is safe here.
      focus.onFocusGained: e =>
        status.text = s"focus: gained (component ${e.componentId})"
        println(s"[FocusExample] focus gained for component ${e.componentId}")

      // Focus lost: a separate listener.
      focus.onFocusLost: e =>
        status.text = s"focus: lost (component ${e.componentId})"
        println(s"[FocusExample] focus lost for component ${e.componentId}")

      // --- toggle focus programmatically --------------------------------------
      // Give / take first responder with the window's real focusView path, so
      // the events are self-demonstrating. In real use focus also changes when
      // the user clicks the component or tabs to it.
      var focused = false
      val toggle = Button.create("Toggle focus", window, Rectangle(40, 100, 160, 40))
      toggle.onAction: _ =>
        focused = !focused
        if focused then window.focusView(focus.nativeHandle)
        else window.focusView(0L)
        println(s"[FocusExample] toggle clicked -> focused=$focused")

      // --- quit -----------------------------------------------------------------
      val quit = Button.create("Quit", window, Rectangle(340, 60, 100, 40))
      quit.onAction: _ =>
        println("[FocusExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[FocusExample] window closed")
        Ui.requestStop()

      window.open()

      // Real focus events reach a component when it is the window's first
      // responder. Make the focus component the first responder after opening,
      // so the example opens with focus gained reported.
      window.focusView(focus.nativeHandle)

      println(
        "[FocusExample] window open — click 'Toggle focus' to give / take " +
          "focus, or close the window to exit"
      )

    println("[FocusExample] done")