package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.StatusBar
import osui.ui.Ui
import osui.ui.Window

/**
 * Status bar example — a strip along the bottom of a window that carries a
 * status message.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.StatusBarExample"
 * }}}
 *
 * Like the toolbar, a status bar is window-attached: it belongs to the window
 * rather than being parented into a view, so it carries no bounds of its own —
 * it is pinned to the bottom of the window and stretched to its width. Its
 * content is its message. This example attaches a status bar to the window,
 * reports into it from a button, and toggles its visibility.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a status bar attached to a window.
 * 2. Reporting a status message into the bar from a button.
 * 3. Toggling the bar's own visibility with a button.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards. The
 * status bar is laid out by the window (pinned to the bottom), so the example's
 * own controls are placed in the window's content view above it as usual.
 */
object StatusBarExample:

  private val WindowWidth  = 480
  private val WindowHeight = 320

  def main(args: Array[String]): Unit =
    println("[StatusBarExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Status Bar Example", WindowWidth, WindowHeight)

      // --- the status bar, attached to the window ----------------------------
      val bar = StatusBar.create(window)
      bar.message = "Ready"

      // --- a button that reports into the status bar -------------------------
      val report = Button.create("Report status", window, Rectangle(40, 200, 180, 32))
      var count = 0
      report.onAction: _ =>
        count += 1
        bar.message = s"Reported $count time(s)"
        println(s"[StatusBarExample] reported status ($count)")

      // --- visibility control -------------------------------------------------
      var shown = true
      val toggle = Button.create("Hide status bar", window, Rectangle(40, 150, 180, 32))
      toggle.onAction: _ =>
        shown = !shown
        bar.setVisible(shown)
        toggle.text = if shown then "Hide status bar" else "Show status bar"
        println(s"[StatusBarExample] status bar visible = $shown")

      val quit = Button.create("Quit", window, Rectangle(340, 150, 100, 32))
      quit.onAction: _ =>
        println("[StatusBarExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[StatusBarExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[StatusBarExample] window open — report a status, toggle the status " +
          "bar's visibility, or close the window to exit"
      )

    println("[StatusBarExample] done")