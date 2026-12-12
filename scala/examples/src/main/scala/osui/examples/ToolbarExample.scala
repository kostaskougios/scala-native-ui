package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Toolbar
import osui.ui.Ui
import osui.ui.Window

/**
 * Toolbar example — a row of items carried by a window, the way a window's
 * toolbar sits beneath its title bar.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.ToolbarExample"
 * }}}
 *
 * Unlike a view-parented widget, a toolbar is window-attached: it belongs to the
 * window rather than being parented into a view, so it carries no bounds of its
 * own. Its structure is its items — each a bordered, clickable button. This
 * example attaches a toolbar to the window, adds a few items, reports which one
 * the user activated, and toggles the toolbar's visibility.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a toolbar attached to a window.
 * 2. Adding named items to the toolbar; each item is a clickable button.
 * 3. Firing an item's action event — the status label reports which was
 *    activated.
 * 4. Toggling the toolbar's own visibility with a button.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards. The
 * toolbar itself is laid out by the window (beneath the title bar), so the
 * example's own controls are placed in the window's content view as usual.
 */
object ToolbarExample:

  private val WindowWidth  = 480
  private val WindowHeight = 320

  def main(args: Array[String]): Unit =
    println("[ToolbarExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Toolbar Example", WindowWidth, WindowHeight)

      // --- the toolbar, attached to the window ------------------------------
      val toolbar = Toolbar.create(window)
      val save  = toolbar.addItem("Save")
      val open  = toolbar.addItem("Open")
      val share = toolbar.addItem("Share")

      // --- status line the item actions report into -------------------------
      val status = Label.create(
        "Activate a toolbar item.", window, Rectangle(40, 60, 400, 24)
      )

      save.onAction: _ =>
        status.text = "Save activated."
        println("[ToolbarExample] Save activated")
      open.onAction: _ =>
        status.text = "Open activated."
        println("[ToolbarExample] Open activated")
      share.onAction: _ =>
        status.text = "Share activated."
        println("[ToolbarExample] Share activated")

      // --- visibility control ------------------------------------------------
      // The toolbar carries its own visibility switch; the items' visibility is
      // not exposed (an item's `visible` is read-only).
      var shown = true
      val toggle = Button.create("Hide toolbar", window, Rectangle(40, 20, 160, 32))
      toggle.onAction: _ =>
        shown = !shown
        toolbar.setVisible(shown)
        toggle.text = if shown then "Hide toolbar" else "Show toolbar"
        println(s"[ToolbarExample] toolbar visible = $shown")

      val quit = Button.create("Quit", window, Rectangle(340, 20, 100, 32))
      quit.onAction: _ =>
        println("[ToolbarExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[ToolbarExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[ToolbarExample] window open — activate a toolbar item, toggle its " +
          "visibility, or close the window to exit"
      )

    println("[ToolbarExample] done")