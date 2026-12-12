package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Panel
import osui.ui.Ui
import osui.ui.Viewport
import osui.ui.Window

/**
 * Scrollable viewport example — a scroll surface that fills a window and
 * scrolls the content it holds.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.ViewportExample"
 * }}}
 *
 * Like the toolbar and the status bar, a viewport is window-attached: it
 * belongs to the window rather than being parented into a view, so it carries
 * no bounds of its own — it is pinned to fill the window's content view and
 * stretches with it. Its content is what it scrolls: the content keeps its own
 * size, which is the size of the scrollable area. A viewport holds at most one
 * piece of content — writing its `content` again replaces the piece already
 * there — which the "Replace content" button demonstrates by swapping in a
 * second, shorter piece of content.
 *
 * The viewport fires no events of its own — scrolling is a view action, not a
 * user gesture the viewport reports — so the event handling here belongs to the
 * buttons: the content swap and the quit. The buttons are added to the window
 * after the viewport, so they float above the scroll surface (AppKit draws
 * later subviews on top).
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards; the
 * content is therefore stacked from its top edge downwards.
 */
object ViewportExample:

  private val WindowWidth  = 560
  private val WindowHeight = 560

  /** Builds a piece of content: a panel `height` tall holding `rows` labels. */
  private def content(parent: Panel, rows: Int, prefix: String): Unit =
    // Stack the labels from the top of the content downwards, 36 points apart.
    var i = 0
    while i < rows do
      Label.create(
        s"$prefix row ${i + 1} of $rows",
        parent,
        Rectangle(20, parent.bounds.height - 30 - i * 36, 440, 24)
      )
      i += 1

  def main(args: Array[String]): Unit =
    println("[ViewportExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Viewport Example", WindowWidth, WindowHeight)

      // --- the viewport, attached to the window -------------------------------
      // The viewport fills the window's content view and stretches with it; it
      // carries no bounds of its own.
      val viewport = Viewport.create(window)

      // The first piece of content: a panel 900 points tall — taller than the
      // window — so the vertical scroller appears.
      val first = Panel.create(window, Rectangle(0, 0, 520, 900))
      content(first, 20, "First")
      viewport.content = first

      // --- the controls: event handling around the viewport -------------------
      // The viewport fires no events of its own; these buttons drive the content
      // swap and the quit.
      val replace = Button.create("Replace content", window, Rectangle(40, 40, 180, 40))
      replace.onAction: _ =>
        // A viewport holds at most one piece of content: writing content again
        // drops the first.
        val second = Panel.create(window, Rectangle(0, 0, 520, 400))
        content(second, 8, "Second")
        viewport.content = second
        println("[ViewportExample] content replaced")

      val quit = Button.create("Quit", window, Rectangle(400, 40, 140, 40))
      quit.onAction: _ =>
        println("[ViewportExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[ViewportExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[ViewportExample] window open — scroll the content, replace it, or " +
          "close the window to exit"
      )

    println("[ViewportExample] done")