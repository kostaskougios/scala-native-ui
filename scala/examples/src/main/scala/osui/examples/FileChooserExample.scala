package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.FileChooser
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * File chooser example — a file chooser with a live status line, showing
 * file-chosen event handling and the chooser's path contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.FileChooserExample"
 * }}}
 *
 * A file chooser lets the user pick a file. Picking fires `onFileChosen`,
 * carrying the picked file's path. A programmatic write (`path = ...`) is
 * silent, like every other widget's programmatic write, so the status line is
 * reconciled by hand. Clicking the chooser opens the system open panel.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a file chooser.
 * 2. The file-chosen event (`onFileChosen`) carrying the picked file's path,
 *    used here for a live status line.
 * 3. Reading the current path back (`path` / `text`).
 * 4. Programmatic changes (`path = ...`): silent, so the status line is
 *    reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object FileChooserExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[FileChooserExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("File Chooser Example", WindowWidth, WindowHeight)

      Label.create("File chooser example", window, Rectangle(40, 420, 480, 28))

      // --- the chooser ---------------------------------------------------------
      Label.create("File:", window, Rectangle(40, 380, 240, 24))
      val chooser = FileChooser.create(window, Rectangle(40, 330, 320, 28))

      // --- status line fed by every pick ---------------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 280, 480, 24))

      def describe(): Unit =
        val p = chooser.path
        status.text = s"status: ${if p.isEmpty then "nothing picked" else p}"

      // Sync the status line with the initial (empty) path.
      describe()

      // File-chosen events: fired when the user picks a file.
      chooser.onFileChosen: event =>
        println(s"[FileChooserExample] picked ${event.path}")
        describe()

      // --- programmatic changes: silent, so reconcile by hand -------------------
      val reset = Button.create("Clear path", window, Rectangle(40, 220, 160, 40))
      reset.onAction: _ =>
        chooser.path = ""
        describe()
        println("[FileChooserExample] programmatically cleared the path")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[FileChooserExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[FileChooserExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[FileChooserExample] window open — click the chooser to pick a file, " +
          "or close the window to exit"
      )

    println("[FileChooserExample] done")