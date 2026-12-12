package osui.examples

import osui.common.Rectangle
import osui.common.UiScreen
import osui.ui.Button
import osui.ui.Label
import osui.ui.Screens
import osui.ui.Ui
import osui.ui.Window

/**
 * Screens example — multi-monitor awareness and DPI reporting.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.ScreensExample"
 * }}}
 *
 * A screen is an environment fact, not a widget: it is not created, carries
 * no handle and is never disposed. This example enumerates the connected
 * screens (name, frame, backing scale factor, main), reports the screen the
 * window is on, and moves the window between screens.
 *
 * What it demonstrates
 * --------------------
 * 1. Enumerating the connected screens and reading their properties.
 * 2. Reporting the screen a window is on.
 * 3. Moving a window onto another screen.
 *
 * AppKit has no setScreen: on NSWindow (probe-verified), so the move places
 * the window's content well inside the target screen's frame — AppKit's
 * frame grows past the content by the title bar and borders — and the
 * window's screen tracks the frame. AppKit's origin is the **bottom-left**
 * corner, so `y` grows upwards; a screen placed to the left of or below the
 * main screen has a negative origin.
 */
object ScreensExample:

  private val WindowWidth  = 520
  private val WindowHeight = 360

  /** Places the window's content well inside `s`'s frame. */
  private def moveTo(s: UiScreen, window: Window): Unit =
    // The content rect sits inset from the screen's frame; the frame grows
    // past the content by the title bar and borders, so the insets leave the
    // whole window on that screen. The size is clamped to the screen so the
    // window fits even on a small display.
    val w = math.max(120, math.min(WindowWidth, s.bounds.width - 120))
    val h = math.max(80, math.min(WindowHeight, s.bounds.height - 180))
    window.setBounds(Rectangle(s.bounds.x + 60, s.bounds.y + 60, w, h))

  def main(args: Array[String]): Unit =
    println("[ScreensExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Screens Example", WindowWidth, WindowHeight)

      // --- the screens, enumerated --------------------------------------------
      val screens = Screens.all
      println(s"[ScreensExample] ${screens.size} screen(s) connected")
      screens.foreach: s =>
        println(
          s"[ScreensExample]   ${s.name} bounds=${s.bounds} " +
            s"scale=${s.scaleFactor} main=${s.isMain}"
        )

      val status = Label.create("", window, Rectangle(40, 280, 440, 24))
      status.text = s"${screens.size} screen(s) connected"

      // --- report the window's own screen -------------------------------------
      val report = Button.create("Report screen", window, Rectangle(40, 220, 180, 32))
      report.onAction: _ =>
        window.screen match
          case Some(s) =>
            status.text = s"on ${s.name} — scale ${s.scaleFactor}, main=${s.isMain}"
            println(s"[ScreensExample] window is on ${s.name} (scale ${s.scaleFactor})")
          case None =>
            status.text = "no screen"
            println("[ScreensExample] window has no screen")

      // --- move the window between screens ------------------------------------
      // The move cycles through the screens; on a single-screen machine it
      // simply re-places the window on the screen it is already on.
      val move = Button.create("Move to next screen", window, Rectangle(40, 170, 180, 32))
      var cursor = 0
      move.onAction: _ =>
        val all = Screens.all
        if all.isEmpty then
          status.text = "no screens to move to"
          println("[ScreensExample] no screens to move to")
        else
          cursor = (cursor + 1) % all.size
          val target = all(cursor)
          moveTo(target, window)
          status.text = s"moved to ${target.name} (scale ${target.scaleFactor})"
          println(s"[ScreensExample] moved to ${target.name}")

      val quit = Button.create("Quit", window, Rectangle(360, 170, 120, 32))
      quit.onAction: _ =>
        println("[ScreensExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[ScreensExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[ScreensExample] window open — report the window's screen, move it " +
          "between screens, or close the window to exit"
      )

    println("[ScreensExample] done")