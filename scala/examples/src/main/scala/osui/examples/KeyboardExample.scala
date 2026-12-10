package osui.examples

import osui.common.KeyModifiers
import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Keyboard
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Keyboard example — a focusable keyboard component that reports real key
 * presses and releases, showing key-event handling and shortcut modifiers.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.KeyboardExample"
 * }}}
 *
 * A keyboard is a focus target, not a display: it has no text of its own. Real
 * key events reach it only when it is the window's first responder (and the
 * window is key), so the example makes it the first responder after opening the
 * window. Press and release are separate listeners; a shortcut is matched on
 * the press by testing the modifier bitmask.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a keyboard component and making it the first responder so real
 *    key events reach it.
 * 2. The key-down / key-up events, each carrying the key text, the hardware
 *    keycode and the held modifier keys (an osui.common.KeyModifiers bitmask).
 * 3. Matching a shortcut (Command held) on the press.
 * 4. Why the key listener can update the status line directly (real key events
 *    fire on the UI thread, the run-loop thread).
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object KeyboardExample:

  private val WindowWidth  = 480
  private val WindowHeight = 360

  def main(args: Array[String]): Unit =
    println("[KeyboardExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Keyboard Example", WindowWidth, WindowHeight)

      Label.create("Keyboard example", window, Rectangle(40, 300, 400, 28))

      // --- the keyboard itself: a focus target, not a display ------------------
      val keyboard = Keyboard.create(window, Rectangle(40, 210, 400, 60))

      // --- status line, updated by the key listeners ---------------------------
      val status = Label.create("status: press a key", window, Rectangle(40, 160, 400, 24))

      // Key-down: for real key events this fires on the UI thread (the
      // run-loop thread), so the status update below is safe here. A shortcut
      // is matched on the press by testing the modifier bitmask.
      keyboard.onKeyDown: e =>
        val held =
          if (e.modifiers & KeyModifiers.Meta) != 0 then "Cmd+"
          else if (e.modifiers & KeyModifiers.Control) != 0 then "Ctrl+"
          else if (e.modifiers & KeyModifiers.Alt) != 0 then "Alt+"
          else if (e.modifiers & KeyModifiers.Shift) != 0 then "Shift+"
          else ""
        status.text = s"down: '${e.key}' (keyCode ${e.keyCode}) $held"
        println(s"[KeyboardExample] key down '${e.key}' keyCode=${e.keyCode} modifiers=${e.modifiers}")
        if (e.modifiers & KeyModifiers.Meta) != 0 then
          println(s"[KeyboardExample]   -> shortcut: Command+${e.key}")

      // Key-up: a separate listener. A release is usually not where a shortcut
      // is matched, but it is reported here for completeness.
      keyboard.onKeyUp: e =>
        status.text = s"up: '${e.key}' (keyCode ${e.keyCode})"
        println(s"[KeyboardExample] key up '${e.key}' keyCode=${e.keyCode}")

      // --- quit -----------------------------------------------------------------
      val quit = Button.create("Quit", window, Rectangle(340, 60, 100, 40))
      quit.onAction: _ =>
        println("[KeyboardExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[KeyboardExample] window closed")
        Ui.requestStop()

      window.open()

      // Real key events reach a component only when it is the window's first
      // responder (and the window is key). Make the keyboard the first
      // responder, so the keys you press are the keys it reports.
      window.focusView(keyboard.nativeHandle)

      println(
        "[KeyboardExample] window open — press keys (try Command+S, " +
          "Control+Q), or close the window to exit"
      )

    println("[KeyboardExample] done")