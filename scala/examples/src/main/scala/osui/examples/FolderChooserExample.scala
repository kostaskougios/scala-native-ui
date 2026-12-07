package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.FolderChooser
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Folder chooser example — a folder chooser with a live status line, showing
 * folder-chosen event handling and the chooser's path contract.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.FolderChooserExample"
 * }}}
 *
 * A folder chooser is a file chooser whose panel picks directories instead of
 * files. Picking fires `onFileChosen`, carrying the picked folder's path. A
 * programmatic write (`path = ...`) is silent, like every other widget's
 * programmatic write, so the status line is reconciled by hand. Clicking the
 * chooser opens the system open panel, restricted to directories.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a folder chooser.
 * 2. The folder-chosen event (`onFileChosen`) carrying the picked folder's
 *    path, used here for a live status line.
 * 3. Reading the current path back (`path` / `text`).
 * 4. Programmatic changes (`path = ...`): silent, so the status line is
 *    reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object FolderChooserExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[FolderChooserExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Folder Chooser Example", WindowWidth, WindowHeight)

      Label.create("Folder chooser example", window, Rectangle(40, 420, 480, 28))

      // --- the chooser ---------------------------------------------------------
      Label.create("Folder:", window, Rectangle(40, 380, 240, 24))
      val chooser = FolderChooser.create(window, Rectangle(40, 330, 320, 28))

      // --- status line fed by every pick ---------------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 280, 480, 24))

      def describe(): Unit =
        val p = chooser.path
        status.text = s"status: ${if p.isEmpty then "nothing picked" else p}"

      // Sync the status line with the initial (empty) path.
      describe()

      // Folder-chosen events: fired when the user picks a folder.
      chooser.onFileChosen: event =>
        println(s"[FolderChooserExample] picked ${event.path}")
        describe()

      // --- programmatic changes: silent, so reconcile by hand -------------------
      val reset = Button.create("Clear path", window, Rectangle(40, 220, 160, 40))
      reset.onAction: _ =>
        chooser.path = ""
        describe()
        println("[FolderChooserExample] programmatically cleared the path")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[FolderChooserExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[FolderChooserExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[FolderChooserExample] window open — click the chooser to pick a folder, " +
          "or close the window to exit"
      )

    println("[FolderChooserExample] done")