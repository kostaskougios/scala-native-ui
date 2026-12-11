package osui.examples

import osui.common.Rectangle
import osui.ui.Alert
import osui.ui.Label
import osui.ui.MenuBar
import osui.ui.Ui
import osui.ui.Window

/**
 * Menu bar example — the application menu bar with its top-level menus and the
 * items each of them drops down.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.MenuBarExample"
 * }}}
 *
 * On macOS the menu bar is application-global: there is exactly one
 * (`NSApp.mainMenu`) and every window shares it. This example installs the bar
 * and adds a few top-level menus (File, Edit, Help & About); each menu's title
 * names it in the bar, and writing a title renames it. Each menu's dropdown is
 * then filled with plain items, separator lines and a tickable check item, and
 * a few of the lines are wired to listeners so their activation (and the check
 * item's toggle) is printed here as it fires. The Help menu's About line opens
 * a message box crediting the example's author.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating the application menu bar.
 * 2. Adding top-level menus in order.
 * 3. Renaming a menu by writing its title.
 * 4. Filling each menu's dropdown with items, separators and a check item.
 * 5. Listening for a menu item's activation and a check item's toggle.
 * 6. Opening a message box (alert) from a menu item's action.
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
        "Open File, Edit or Help & About at the top of the screen.",
        window,
        Rectangle(40, 200, 400, 24)
      )

      // --- the application menu bar ---------------------------------------------
      // On macOS there is exactly one menu bar, shared by every window. Each
      // top-level menu is added in order; its title names it in the bar.
      val bar = MenuBar.create()

      // The File menu: plain items grouped by separators, a tickable check
      // item, and a Quit line that stops the app.
      val file = bar.addMenu("File")
      file.addItem("New").onAction: e =>
        println(s"[MenuBarExample] File > New activated (id ${e.componentId})")
      file.addItem("Open...").onAction: e =>
        println(s"[MenuBarExample] File > Open... activated (id ${e.componentId})")
      file.addSeparator()
      // A tickable check item: activating it flips its state and reports the
      // state it moved from and to.
      file.addCheckItem("Word Wrap", checked = false).onStateChanged: e =>
        println(s"[MenuBarExample] Word Wrap toggled ${e.oldState} -> ${e.newState}")
      file.addSeparator()
      file.addItem("Quit").onAction: e =>
        println(s"[MenuBarExample] File > Quit activated (id ${e.componentId})")
        Ui.requestStop()

      // The Edit menu: plain items grouped by a separator.
      val edit = bar.addMenu("Edit")
      edit.addItem("Undo")
      edit.addItem("Redo")
      edit.addSeparator()
      edit.addItem("Cut")
      edit.addItem("Copy")
      edit.addItem("Paste")

      // The Help menu, renamed below, with an About line.
      val help = bar.addMenu("Help")
      // Writing a menu's title renames it; the bar shows the new name.
      help.title = "Help & About"

      // The About box: a message box crediting the example's author. Its single
      // OK button dismisses it.
      val about = Alert.create(
        "MenuBarExample",
        Seq("OK"),
        informativeText = "Created by Qwen (qwen4:35b-a3b-nvfp4)."
      )

      // Activating the About line runs the message box modally: exec blocks
      // until the user clicks OK, then returns that button's index.
      help.addItem("About MenuBarExample").onAction: e =>
        println(s"[MenuBarExample] About activated (id ${e.componentId})")
        val index = about.exec()
        println(s"[MenuBarExample] About dismissed (button index $index)")

      println(
        s"[MenuBarExample] menu bar installed: " +
          bar.menus.map(m => s"${m.title} (${m.items.size} items)").mkString(", ")
      )

      window.onClose: () =>
        println("[MenuBarExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[MenuBarExample] window open — open the File, Edit or Help & About menu " +
          "at the top of the screen, or close the window to exit"
      )

    println("[MenuBarExample] done")