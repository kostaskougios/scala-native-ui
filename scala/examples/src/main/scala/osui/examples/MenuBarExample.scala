package osui.examples

import osui.common.Rectangle
import osui.ui.Label
import osui.ui.MenuBar
import osui.ui.Ui
import osui.ui.Window

/**
 * Menu bar example — the application menu bar with its top-level menus.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.MenuBarExample"
 * }}}
 *
 * On macOS the menu bar is application-global: there is exactly one
 * (`NSApp.mainMenu`) and every window shares it. This example installs the bar
 * and adds a few top-level menus (File, Edit, Help); each menu's title names it
 * in the bar, and writing a title renames it. What the menus drop down — their
 * items, separators, check items and radio groups — is layered on in a later
 * step, so for now they drop down an empty list.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating the application menu bar.
 * 2. Adding top-level menus in order.
 * 3. Renaming a menu by writing its title.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object MenuBarExample:

  private val WindowWidth  = 480
  private val WindowHeight = 320

  def main(args: Array[String]): Unit =
    println("[MenuBarExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Menu Bar Example", WindowWidth, WindowHeight)

      Label.create("Menu bar example", window, Rectangle(40, 240, 400, 28))
      Label.create(
        "The menu bar sits at the top of the screen (File, Edit, Help).",
        window,
        Rectangle(40, 200, 400, 24)
      )

      // --- the application menu bar ---------------------------------------------
      // On macOS there is exactly one menu bar, shared by every window. Each
      // top-level menu is added in order; its title names it in the bar.
      val bar = MenuBar.create()
      bar.addMenu("File")
      bar.addMenu("Edit")
      val help = bar.addMenu("Help")
      // Writing a menu's title renames it; the bar shows the new name.
      help.title = "Help & About"

      println(
        s"[MenuBarExample] menu bar installed: ${bar.menus.map(_.title).mkString(", ")}"
      )

      window.onClose: () =>
        println("[MenuBarExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[MenuBarExample] window open — look at the menu bar at the top of the " +
          "screen, or close the window to exit"
      )

    println("[MenuBarExample] done")