package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.RadioButton
import osui.ui.RadioButtonGroup
import osui.ui.Ui
import osui.ui.Window

/**
 * Radio button example — two independent groups in one window (file format
 * and orientation), showing exclusive selection, per-button toggle events,
 * group selection events, and silent programmatic selection.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.RadioButtonExample"
 * }}}
 *
 * A radio button is only meaningful inside a group: selecting one member
 * clears the others — natively on macOS, where AppKit groups every button
 * sharing a superview and an action selector. This example hosts two groups
 * in one window to show that they stay independent.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a group and radio buttons inside it, one pre-selected.
 * 2. Exclusive selection: clicking a member clears the group's others,
 *    while the other group is untouched.
 * 3. The per-button toggle event (`onStateChanged`) with both the old and
 *    new state.
 * 4. The group-level selection event (`onSelectionChanged`) carrying the
 *    index of the newly selected member.
 * 5. Programmatic selection (`selectIndex`): silent, like every other
 *    widget's programmatic write, so the status line is reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object RadioButtonExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[RadioButtonExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Radio Button Example", WindowWidth, WindowHeight)

      Label.create("Radio button example", window, Rectangle(40, 420, 480, 28))

      // --- group 1: file format (PNG pre-selected) ----------------------------
      val formatGroup = RadioButtonGroup.create(window)
      val png = RadioButton.create("PNG", formatGroup, Rectangle(70, 340, 200, 24), selected = true)
      val jpeg = RadioButton.create("JPEG", formatGroup, Rectangle(70, 310, 200, 24))
      val tiff = RadioButton.create("TIFF", formatGroup, Rectangle(70, 280, 200, 24))

      // --- group 2: orientation (independent of group 1) ----------------------
      val orientationGroup = RadioButtonGroup.create(window)
      val portrait =
        RadioButton.create("Portrait", orientationGroup, Rectangle(70, 220, 200, 24), selected = true)
      val landscape =
        RadioButton.create("Landscape", orientationGroup, Rectangle(70, 190, 200, 24))

      val radios = Seq(png, jpeg, tiff, portrait, landscape)

      // --- status line fed by every selection ---------------------------------
      val status = Label.create("status: ready", window, Rectangle(40, 140, 480, 24))

      def describe(): Unit =
        val fmt = formatGroup.selected.map(_.text).getOrElse("none")
        val ori = orientationGroup.selected.map(_.text).getOrElse("none")
        status.text = s"status: $fmt / $ori"

      // Sync the status line with the pre-selected radios.
      describe()

      // Per-button events: only the button the user acted on reports one — a
      // member cleared by the group's exclusivity stays silent.
      radios.foreach: radio =>
        radio.onStateChanged: event =>
          println(s"[RadioButtonExample] ${radio.text}: ${event.oldState} -> ${event.newState}")
          describe()

      // Group-level events: fired when the user moves a group's selection.
      formatGroup.onSelectionChanged: event =>
        println(
          s"[RadioButtonExample] format selection -> index ${event.selectedIndex} " +
            formatGroup.selected.map(b => s"(${b.text})").getOrElse("")
        )
      orientationGroup.onSelectionChanged: event =>
        println(
          s"[RadioButtonExample] orientation selection -> index ${event.selectedIndex} " +
            orientationGroup.selected.map(b => s"(${b.text})").getOrElse("")
        )

      // --- programmatic selection: silent, so reconcile by hand ---------------
      val reset = Button.create("Back to PNG / Portrait", window, Rectangle(40, 80, 220, 40))
      reset.onAction: _ =>
        formatGroup.selectIndex(0)
        orientationGroup.selectIndex(0)
        describe()
        println("[RadioButtonExample] programmatically reset to PNG / Portrait")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[RadioButtonExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[RadioButtonExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[RadioButtonExample] window open — click the radios, " +
          "or close the window to exit"
      )

    println("[RadioButtonExample] done")