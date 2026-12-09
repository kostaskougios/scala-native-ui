package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Panel
import osui.ui.Stack
import osui.ui.Ui
import osui.ui.Window

/**
 * Stack / card layout example — a card container that shows exactly one of its
 * children at a time, switched by buttons.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.StackExample"
 * }}}
 *
 * A stack is a container that shows one *card* at a time. Each card is parented
 * into the stack and hidden until the stack shows it; [[Stack.selectedIndex]]
 * picks which card is shown. The stack fires no events of its own — switching a
 * card is a layout action — so the event handling here belongs to the buttons
 * that drive the switch.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a stack inside a window.
 * 2. Adding cards (each a panel holding a label) to the stack.
 * 3. Event handling: the "Card A/B/C" buttons move the shown card, and a status
 *    label reports the index the stack is showing.
 * 4. That the stack shows exactly one card at a time.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards. A card's
 * bounds are relative to the stack, so the cards are laid out in the stack's
 * own coordinate space.
 */
object StackExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[StackExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Stack Example", WindowWidth, WindowHeight)

      Label.create("Stack / card layout example", window, Rectangle(40, 420, 480, 28))

      // --- the stack: a card container that shows one card at a time ---------
      // The stack is placed in the window; its bounds are window-relative.
      val stack = Stack.create(window, Rectangle(40, 150, 480, 250))

      // Each card is a panel parented into the stack, so its bounds are relative
      // to the stack. A card starts hidden until the stack shows it.
      val cardA = Panel.create(stack, Rectangle(0, 0, 480, 250))
      Label.create("This is card A.", cardA, Rectangle(20, 105, 440, 40))
      stack.add(cardA)

      val cardB = Panel.create(stack, Rectangle(0, 0, 480, 250))
      Label.create("This is card B.", cardB, Rectangle(20, 105, 440, 40))
      stack.add(cardB)

      val cardC = Panel.create(stack, Rectangle(0, 0, 480, 250))
      Label.create("This is card C.", cardC, Rectangle(20, 105, 440, 40))
      stack.add(cardC)

      // A status label reports the index the stack is showing.
      val status = Label.create("", window, Rectangle(40, 110, 480, 24))

      // Show the first card to start.
      stack.selectedIndex = 0
      status.text = s"showing card index ${stack.selectedIndex}"

      // --- the switch buttons: event handling that moves the shown card ------
      // The stack fires no events of its own; these buttons drive the switch.
      val showA = Button.create("Card A", window, Rectangle(40, 60, 140, 40))
      showA.onAction: _ =>
        stack.selectedIndex = 0
        status.text = s"showing card index ${stack.selectedIndex}"
        println("[StackExample] showing card A")

      val showB = Button.create("Card B", window, Rectangle(200, 60, 140, 40))
      showB.onAction: _ =>
        stack.selectedIndex = 1
        status.text = s"showing card index ${stack.selectedIndex}"
        println("[StackExample] showing card B")

      val showC = Button.create("Card C", window, Rectangle(360, 60, 140, 40))
      showC.onAction: _ =>
        stack.selectedIndex = 2
        status.text = s"showing card index ${stack.selectedIndex}"
        println("[StackExample] showing card C")

      val quit = Button.create("Quit", window, Rectangle(400, 12, 120, 40))
      quit.onAction: _ =>
        println("[StackExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[StackExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[StackExample] window open — press Card A/B/C to switch cards, " +
          "or close the window to exit"
      )

    println("[StackExample] done")