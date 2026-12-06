package osui.examples

import osui.common.CheckState
import osui.common.Rectangle
import osui.ui.Button
import osui.ui.CheckBox
import osui.ui.Label
import osui.ui.Ui
import osui.ui.Window

/**
 * Check box example — a group of option boxes driven by a parent
 * "select all" box, showing tri-state and toggle-event handling.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.CheckBoxExample"
 * }}}
 *
 * A check box is the first *stateful* widget in the bridge: its event carries
 * the state it moved to together with the state it moved from, which is what
 * makes parent/child coordination possible.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating check boxes, unticked by default.
 * 2. The toggle event (`onStateChanged`) with both the old and new state,
 *    used here for a live status line.
 * 3. Tri-state: a parent box that reads `Mixed` ("some, but not all") when
 *    its children are partially ticked — `CheckState.Off/On/Mixed`.
 * 4. Applying one state to many boxes from a parent's event handler; writing
 *    `state` from Scala is silent, so this cannot recurse.
 * 5. Enabling/disabling other boxes in response to a toggle.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object CheckBoxExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[CheckBoxExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Check Box Example", WindowWidth, WindowHeight)

      Label.create("Check box example", window, Rectangle(40, 420, 480, 28))

      // --- the three options the parent box reflects -------------------------
      val logging = CheckBox.create("Enable logging", window, Rectangle(70, 330, 260, 24))
      val metrics = CheckBox.create("Enable metrics", window, Rectangle(70, 300, 260, 24))
      val tracing = CheckBox.create("Enable tracing", window, Rectangle(70, 270, 260, 24))
      val options = Seq(logging, metrics, tracing)

      println(s"[CheckBoxExample] tri-state supported: ${logging.supportsMixedState}")

      // --- status line fed by every option toggle -----------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 165, 480, 24))
      options.foreach: box =>
        box.onStateChanged: event =>
          status.text = s"status: ${box.text}: ${event.oldState} -> ${event.newState}"
          println(
            s"[CheckBoxExample] ${box.text}: ${event.oldState} -> ${event.newState}"
          )
      // --- parent: On when all ticked, Off when none, Mixed when some ---------
      val all = CheckBox.create("Enable all", window, Rectangle(40, 370, 220, 24))

      // Keep the parent in step after every child toggle. Writing `state`
      // from Scala is silent, so this cannot recurse into the child handlers.
      def syncParent(): Unit =
        val ticked = options.count(_.isChecked)
        all.state = ticked match
          case 0 => CheckState.Off
          case n if n == options.size => CheckState.On
          case _ => CheckState.Mixed

      options.foreach: box =>
        box.onStateChanged(_ => syncParent())

      // Clicking the parent applies one state to every child: tick all unless
      // they are all already ticked, in which case clear all.
      all.onStateChanged: event =>
        val ticked = options.count(_.isChecked)
        val target = if (ticked < options.size) CheckState.On else CheckState.Off
        options.foreach(box => box.state = target)
        println(
          s"[CheckBoxExample] 'Enable all' toggled ${event.oldState} -> ${event.newState}, applied $target to all options"
        )
        syncParent()

      // --- a box that enables/disables the others ------------------------------
      val disableBox =
        CheckBox.create("Disable the options", window, Rectangle(40, 215, 260, 24))
      disableBox.onStateChanged: event =>
        val enabled = !event.newState.isTicked
        options.foreach(box => box.setEnabled(enabled))
        status.text = if (enabled) "status: options enabled" else "status: options disabled"
        println(
          s"[CheckBoxExample] 'Disable the options' toggled ${event.oldState} -> ${event.newState} -> options ${if (enabled) "enabled" else "disabled"}"
        )

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[CheckBoxExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[CheckBoxExample] window closed")
        Ui.requestStop()

      window.open()
      println("[CheckBoxExample] window open — tick the boxes, or close the window to exit")

    println("[CheckBoxExample] done")