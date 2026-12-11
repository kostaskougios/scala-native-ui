package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.ContextMenu
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Context menu example — the pop-up menu that appears where the user asks for
 * it: right-click a widget to pop up its menu, or show a menu on demand with
 * [[osui.ui.ContextMenu.popUp]].
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.ContextMenuExample"
 * }}}
 *
 * On macOS a context menu is a menu attached to a view (`view.menu`): AppKit
 * pops it up when the user right-clicks (control-clicks) the view, so no event
 * handler is needed — attaching the menu is all it takes. A window's menu is
 * carried by its content view, so right-clicking anywhere on the window
 * background pops it up too.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a context menu and filling it with the same items a menu-bar
 *    menu carries: plain lines, a separator, a check item and a radio group.
 * 2. Attaching the menu to a button: right-click the button to pop it up.
 * 3. Attaching a menu to the window itself.
 * 4. Showing a menu on demand with popUp: clicking the button pops the menu
 *    up over the button (the point is relative to the attached widget's view).
 * 5. Listening for the menu items' events as they fire from a popped-up menu.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object ContextMenuExample:

  private val WindowWidth  = 480
  private val WindowHeight = 320

  def main(args: Array[String]): Unit =
    println("[ContextMenuExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Context Menu Example", WindowWidth, WindowHeight)

      Label.create(
        "Right-click a widget — or click the pop-up button.",
        window,
        Rectangle(40, 260, 400, 28)
      )

      // --- a menu attached to the button --------------------------------------
      // The button carries a context menu: right-clicking (control-clicking)
      // the button pops it up. Its items are the ones a menu-bar menu carries —
      // plain lines, a separator, a check item and a radio group.
      val button = Button.create("Right-click me", window, Rectangle(40, 180, 200, 32))
      val buttonMenu = ContextMenu.create()
      buttonMenu.addItem("Copied!").onAction: e =>
        println(s"[ContextMenuExample] button menu item activated (id ${e.componentId})")
      buttonMenu.addSeparator()
      buttonMenu.addCheckItem("Bold", checked = false).onStateChanged: e =>
        println(s"[ContextMenuExample] Bold toggled ${e.oldState} -> ${e.newState}")
      val sizeGroup = buttonMenu.addRadioGroup()
      buttonMenu.addRadioItem("Small", sizeGroup, selected = true)
      buttonMenu.addRadioItem("Large", sizeGroup, selected = false)
      button.contextMenu = Some(buttonMenu)

      // --- a menu attached to the window --------------------------------------
      // A window's menu is carried by its content view, so right-clicking the
      // window background pops this one up too.
      val windowMenu = ContextMenu.create()
      windowMenu.addItem("Hello from the window").onAction: e =>
        println(s"[ContextMenuExample] window menu item activated (id ${e.componentId})")
      window.contextMenu = Some(windowMenu)

      // --- popUp: show a menu on demand ---------------------------------------
      // popUp blocks until the menu is dismissed. This menu is attached to the
      // button, so the point is relative to the button's view: (20, 20) pops
      // the menu up over the button itself.
      val popUpButton = Button.create("Pop up a menu", window, Rectangle(40, 120, 200, 32))
      val popUpMenu = ContextMenu.create()
      popUpMenu.addItem("Popped up on demand").onAction: e =>
        println(s"[ContextMenuExample] pop-up menu item activated (id ${e.componentId})")
      popUpButton.contextMenu = Some(popUpMenu)
      popUpButton.onAction: e =>
        println(s"[ContextMenuExample] pop-up button clicked — showing the menu")
        popUpMenu.popUp(20, 20)

      println(
        s"[ContextMenuExample] menus attached: button (${buttonMenu.items.size} items), " +
          s"window (${windowMenu.items.size} items), pop-up (${popUpMenu.items.size} items)"
      )

      window.onClose: () =>
        println("[ContextMenuExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[ContextMenuExample] window open — right-click the button or the window " +
          "background, click the pop-up button, or close the window to exit"
      )

    println("[ContextMenuExample] done")