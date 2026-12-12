package osui.examples

import osui.common.Rectangle
import osui.common.SplitOrientation
import osui.ui.Button
import osui.ui.Label
import osui.ui.Panel
import osui.ui.SplitPane
import osui.ui.Ui
import osui.ui.Window

/**
 * Split pane example — containers that divide their area into panes separated
 * by a divider the user can drag.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.SplitPaneExample"
 * }}}
 *
 * A split pane is a container whose children are panes, laid out side by side
 * (the [[SplitOrientation.Horizontal]] orientation) or stacked (the
 * [[SplitOrientation.Vertical]] orientation). The divider between the panes can
 * be dragged by the user, or moved programmatically with
 * [[SplitPane.dividerPosition_=`]] — the position of the first divider,
 * measured from the leading edge: the left edge when the panes sit side by
 * side, the top edge when they are stacked.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a split pane inside a window, in both orientations.
 * 2. Adding panes (each a panel holding a label) to the split pane; adding or
 *    removing a pane re-tiles the panes.
 * 3. Moving the divider programmatically with a button, and reading the new
 *    position back.
 * 4. That the split pane fires no events of its own — dragging a divider is a
 *    layout action, so the event handling here belongs to the buttons.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards. A
 * pane's bounds are relative to the split pane, so the panes are laid out in
 * the split pane's own coordinate space.
 */
object SplitPaneExample:

  private val WindowWidth  = 560
  private val WindowHeight = 520

  def main(args: Array[String]): Unit =
    println("[SplitPaneExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Split Pane Example", WindowWidth, WindowHeight)

      Label.create("Split pane example", window, Rectangle(40, 460, 480, 28))

      // --- horizontal: panes side by side, divider runs vertically ----------
      // The split pane is placed in the window; its bounds are window-relative.
      val sideBySide = SplitPane.create(
        window, Rectangle(40, 280, 480, 160), SplitOrientation.Horizontal
      )

      // Each pane is a panel parented into the split pane, so its bounds are
      // relative to the split pane. The panes fill the split pane; the divider
      // between them is inserted automatically.
      val leftPane = Panel.create(sideBySide, Rectangle(0, 0, 240, 160))
      Label.create("Left pane.", leftPane, Rectangle(20, 60, 200, 40))
      sideBySide.add(leftPane)

      val rightPane = Panel.create(sideBySide, Rectangle(240, 0, 240, 160))
      Label.create("Right pane.", rightPane, Rectangle(20, 60, 200, 40))
      sideBySide.add(rightPane)

      // --- vertical: panes stacked, divider runs horizontally ---------------
      val stacked = SplitPane.create(
        window, Rectangle(40, 120, 480, 140), SplitOrientation.Vertical
      )

      val topPane = Panel.create(stacked, Rectangle(0, 70, 480, 70))
      Label.create("Top pane.", topPane, Rectangle(20, 15, 200, 40))
      stacked.add(topPane)

      val bottomPane = Panel.create(stacked, Rectangle(0, 0, 480, 70))
      Label.create("Bottom pane.", bottomPane, Rectangle(20, 15, 200, 40))
      stacked.add(bottomPane)

      // --- divider control: event handling that moves the divider -----------
      // The split pane fires no events of its own; this button moves the
      // divider programmatically and reports the new position.
      val status = Label.create("", window, Rectangle(40, 84, 480, 24))

      var moved = false
      val moveDivider = Button.create("Move divider", window, Rectangle(40, 36, 140, 40))
      moveDivider.onAction: _ =>
        // Flip between a small and a large leading pane: a position both panes
        // can honour round-trips exactly.
        val target = if moved then 120 else 300
        sideBySide.dividerPosition = target
        moved = !moved
        status.text =
          s"divider at ${sideBySide.dividerPosition} pt from the left edge"
        println(s"[SplitPaneExample] divider moved to ${sideBySide.dividerPosition}")

      val quit = Button.create("Quit", window, Rectangle(400, 12, 120, 40))
      quit.onAction: _ =>
        println("[SplitPaneExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[SplitPaneExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[SplitPaneExample] window open — drag a divider, press Move divider " +
          "to move it programmatically, or close the window to exit"
      )

    println("[SplitPaneExample] done")