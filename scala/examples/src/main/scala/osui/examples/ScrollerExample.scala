package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Panel
import osui.ui.Scroller
import osui.ui.Ui
import osui.ui.Window

/**
 * Scrollable content container example — a container whose content scrolls when
 * it outgrows the visible area.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.ScrollerExample"
 * }}}
 *
 * A scroller shows as much of its content as fits and provides scrollers for
 * the rest. The content is adopted as the scroll view's document view: it keeps
 * its own size, which is the size of the scrollable area. A scroller holds at
 * most one piece of content — adding a child to a scroller that already holds
 * one removes the child already there — which the "Replace content" button
 * demonstrates by swapping in a second, shorter piece of content.
 *
 * The scroller fires no events of its own — scrolling is a view action, not a
 * user gesture the scroller reports — so the event handling here belongs to the
 * buttons around it: one swaps the content, the other quits.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards; the
 * content is therefore stacked from its top edge downwards.
 */
object ScrollerExample:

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
    println("[ScrollerExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Scroller Example", WindowWidth, WindowHeight)

      Label.create("Scrollable content example", window, Rectangle(40, 510, 480, 28))

      // --- the scroller: a container whose content scrolls when it overflows --
      // The scroller is placed in the window; its bounds are window-relative.
      val scroller = Scroller.create(window, Rectangle(40, 220, 480, 260))

      // The first piece of content: a panel 600 points tall — twice the
      // scroller's visible height — so the vertical scroller appears.
      val first = Panel.create(window, Rectangle(0, 0, 480, 600))
      content(first, 14, "First")
      scroller.add(first)

      // A status label reports what happened.
      val status = Label.create("", window, Rectangle(40, 190, 480, 24))

      // --- the controls: event handling around the scroller -------------------
      // The scroller fires no events of its own; these buttons drive the
      // content swap and the quit.
      val replace = Button.create("Replace content", window, Rectangle(40, 130, 180, 40))
      replace.onAction: _ =>
        // A scroller holds at most one piece of content: adding the second
        // drops the first.
        val second = Panel.create(window, Rectangle(0, 0, 480, 300))
        content(second, 6, "Second")
        scroller.add(second)
        status.text = "content replaced — the scroller now scrolls the second piece"
        println("[ScrollerExample] content replaced")

      val quit = Button.create("Quit", window, Rectangle(400, 130, 140, 40))
      quit.onAction: _ =>
        println("[ScrollerExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[ScrollerExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[ScrollerExample] window open — scroll the content, replace it, or " +
          "close the window to exit"
      )

    println("[ScrollerExample] done")