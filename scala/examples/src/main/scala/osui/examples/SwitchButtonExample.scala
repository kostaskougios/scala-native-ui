package osui.examples

import osui.common.CheckState
import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.SwitchButton
import osui.ui.Ui
import osui.ui.Window

/**
 * Switch button example — a settings-style panel of toggles driving a live
 * status line, showing the toggle-event handling of a bare switch.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.SwitchButtonExample"
 * }}}
 *
 * A switch button is a check box in all but appearance: the same on/off
 * state and the same toggle event (`onStateChanged` carrying the old and
 * new state), rendered as a sliding switch. It carries no title of its own,
 * so the label next to it does the naming, and it has no mixed state.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating switch buttons, off by default, and one created on.
 * 2. The toggle event (`onStateChanged`) with both the old and new state,
 *    used here for a live status line.
 * 3. A master switch that enables/disables the others in response to a
 *    toggle — writing `setEnabled` is not an event, so this cannot recurse.
 * 4. Reading a switch's state on demand (`isChecked`).
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object SwitchButtonExample:

  private val WindowWidth  = 480
  private val WindowHeight = 420

  def main(args: Array[String]): Unit =
    println("[SwitchButtonExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Switch Button Example", WindowWidth, WindowHeight)

      Label.create("Switch button example", window, Rectangle(40, 360, 400, 28))

      // --- the settings toggles ------------------------------------------------
      val wifi = SwitchButton.create(window, Rectangle(200, 300, 44, 24))
      val bluetooth = SwitchButton.create(window, Rectangle(200, 260, 44, 24))
      val notifications = SwitchButton.create(window, Rectangle(200, 220, 44, 24))
      val toggles = Seq(wifi, bluetooth, notifications)

      // A bare switch carries no title, so a label names each row.
      Label.create("Wi-Fi", window, Rectangle(60, 300, 130, 24))
      Label.create("Bluetooth", window, Rectangle(60, 260, 130, 24))
      Label.create("Notifications", window, Rectangle(60, 220, 130, 24))

      println(s"[SwitchButtonExample] mixed state supported: ${wifi.supportsMixedState}")

      // --- status line fed by every toggle -------------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 170, 400, 24))
      toggles.foreach: sw =>
        sw.onStateChanged: event =>
          val name =
            if (sw eq wifi) "Wi-Fi"
            else if (sw eq bluetooth) "Bluetooth"
            else "Notifications"
          status.text = s"status: $name ${event.oldState} -> ${event.newState}"
          println(
            s"[SwitchButtonExample] $name: ${event.oldState} -> ${event.newState}"
          )

      // --- master switch: enables/disables the others ---------------------------
      // Writing `setEnabled` fires no event, so this cannot recurse.
      val master = SwitchButton.create(window, Rectangle(200, 120, 44, 24))
      Label.create("Enable all settings", window, Rectangle(40, 120, 150, 24))
      master.onStateChanged: event =>
        val enabled = event.newState.isTicked
        toggles.foreach(sw => sw.setEnabled(enabled))
        println(
          s"[SwitchButtonExample] master toggled ${event.oldState} -> ${event.newState}, settings ${if (enabled) "enabled" else "disabled"}"
        )

      // --- a switch created already on ------------------------------------------
      val beta = SwitchButton.create(window, Rectangle(200, 80, 44, 24), on = true)
      Label.create("Beta features", window, Rectangle(60, 80, 130, 24))
      println(s"[SwitchButtonExample] beta starts on: ${beta.isChecked}")

      val quit = Button.create("Quit", window, Rectangle(320, 30, 120, 40))
      quit.onAction: _ =>
        println("[SwitchButtonExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[SwitchButtonExample] window closed")
        Ui.requestStop()

      window.open()
      println("[SwitchButtonExample] window open — flip the switches, or close the window to exit")

    println("[SwitchButtonExample] done")