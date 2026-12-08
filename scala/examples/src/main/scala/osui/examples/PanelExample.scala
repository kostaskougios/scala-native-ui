package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.CheckBox
import osui.ui.GroupBox
import osui.ui.Label
import osui.ui.Panel
import osui.ui.Ui
import osui.ui.Window

/**
 * Panel / group box example — the first containers: a titled group box and a
 * plain panel each holding widgets, showing that a container is itself placed
 * in a window and adopts the widgets parented into it.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.PanelExample"
 * }}}
 *
 * A panel is the generic container: it is placed inside a window and holds
 * child widgets. A group box is a panel whose border carries a title. Neither
 * fires events of its own — it is the surface other widgets are laid out on —
 * so the event handling here belongs to the widgets inside the containers.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a group box with a title and placing widgets inside it.
 * 2. Creating a plain panel and placing a widget inside it.
 * 3. Event handling for a widget inside a container (the check box's toggle
 *    event drives a status label that lives in the same group box).
 * 4. The group box's title, and that its `text` is that same title.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards. A child
 * widget's bounds are relative to its container, so the widgets inside the
 * group box are laid out in the group box's own coordinate space.
 */
object PanelExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[PanelExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Panel Example", WindowWidth, WindowHeight)

      Label.create("Panel / group box example", window, Rectangle(40, 420, 480, 28))

      // --- a titled group box holding a check box and a status label ----------
      // The group box is placed in the window; its bounds are window-relative.
      val groupBox = GroupBox.create(
        window,
        Rectangle(40, 250, 480, 150),
        title = "Options"
      )
      println(s"[PanelExample] group box title: ${groupBox.title}")

      // The check box and the status label are parented into the group box, so
      // their bounds are relative to the group box, not the window.
      val option = CheckBox.create("Enable the feature", groupBox, Rectangle(20, 90, 300, 24))
      val status = Label.create("status: ready", groupBox, Rectangle(20, 40, 440, 24))

      // The check box's toggle event drives the status label that lives in the
      // same group box.
      option.onStateChanged: event =>
        status.text = s"status: ${option.text}: ${event.oldState} -> ${event.newState}"
        println(
          s"[PanelExample] option toggled ${event.oldState} -> ${event.newState}"
        )

      // --- a plain panel holding a button -------------------------------------
      // A panel carries no title; it is the surface other widgets are laid out
      // on. Its bounds are window-relative.
      val panel = Panel.create(window, Rectangle(40, 120, 480, 100))

      // The button is parented into the panel, so its bounds are relative to
      // the panel.
      val action = Button.create("Act", panel, Rectangle(20, 30, 140, 40))
      action.onAction: _ =>
        println("[PanelExample] Act clicked")

      val quit = Button.create("Quit", window, Rectangle(400, 40, 120, 40))
      quit.onAction: _ =>
        println("[PanelExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[PanelExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[PanelExample] window open — toggle the check box or press Act, " +
          "or close the window to exit"
      )

    println("[PanelExample] done")