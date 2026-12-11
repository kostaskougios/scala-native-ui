package osui.examples

import osui.common.Rectangle
import osui.ui.Label
import osui.ui.MenuBar
import osui.ui.Ui
import osui.ui.Window

/**
 * Menu items example — the dropdown of a menu bar's menus: plain items,
 * separator lines, tickable check items and the mutually exclusive radio items
 * of a radio group.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.MenuItemsExample"
 * }}}
 *
 * This builds on the menu bar example: the bar and its top-level menus are
 * created the same way, and this example then fills each menu's dropdown. Open
 * a menu at the top of the screen and activate its lines — the activation,
 * toggle and selection events are printed here as they fire.
 *
 * What it demonstrates
 * --------------------
 * 1. Adding plain menu items and listening for their activation.
 * 2. Adding separator lines between groups of items.
 * 3. Adding tickable check items and listening for their toggles.
 * 4. Adding a radio group and listening for selection changes; selecting one
 *    member clears the others.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object MenuItemsExample:

  private val WindowWidth  = 480
  private val WindowHeight = 320

  def main(args: Array[String]): Unit =
    println("[MenuItemsExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Menu Items Example", WindowWidth, WindowHeight)

      Label.create("Menu items example", window, Rectangle(40, 240, 400, 28))
      Label.create(
        "Open the File or View menu at the top of the screen.",
        window,
        Rectangle(40, 200, 400, 24)
      )

      // --- the application menu bar ---------------------------------------------
      val bar = MenuBar.create()

      // --- the File menu: plain items + a separator + a check item --------------
      val file = bar.addMenu("File")
      file.addItem("New").onAction: e =>
        println(s"[MenuItemsExample] File > New activated (id ${e.componentId})")
      file.addItem("Open...").onAction: e =>
        println(s"[MenuItemsExample] File > Open... activated (id ${e.componentId})")

      // A separator line groups the items above from the ones below.
      file.addSeparator()

      // A tickable check item: activating it flips its state and reports the
      // state it moved from and to.
      val wrap = file.addCheckItem("Word Wrap", checked = false)
      wrap.onStateChanged: e =>
        println(
          s"[MenuItemsExample] Word Wrap toggled ${e.oldState} -> ${e.newState}"
        )

      file.addSeparator()
      file.addItem("Quit").onAction: e =>
        println(s"[MenuItemsExample] File > Quit activated (id ${e.componentId})")
        Ui.requestStop()

      // --- the View menu: a radio group ------------------------------------------
      val view = bar.addMenu("View")
      val size = view.addRadioGroup()
      view.addRadioItem("Small",  size, selected = false)
      // `Medium` starts selected; the group keeps at most one member selected.
      val medium = view.addRadioItem("Medium", size, selected = true)
      view.addRadioItem("Large",  size, selected = false)

      // The group reports the index of the newly selected member; selecting one
      // clears the others.
      size.onSelectionChanged: e =>
        val name = size.items(e.selectedIndex).title
        println(s"[MenuItemsExample] View size changed to $name (index ${e.selectedIndex})")

      println(
        s"[MenuItemsExample] File menu: ${file.items.size} items; " +
          s"View radio group: ${size.items.size} members, " +
          s"initially selected: ${medium.selected} (index ${size.selectedIndex})"
      )

      window.onClose: () =>
        println("[MenuItemsExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[MenuItemsExample] window open — open the File or View menu at the top " +
          "of the screen, or close the window to exit"
      )

    println("[MenuItemsExample] done")