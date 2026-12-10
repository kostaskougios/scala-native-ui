package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.CheckBox
import osui.ui.Label
import osui.ui.Slider
import osui.ui.TextField
import osui.ui.Ui
import osui.ui.Window

/**
 * Accessibility example — a small form whose widgets carry an accessibility
 * label and role, showing the accessibility hooks.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.AccessibilityExample"
 * }}}
 *
 * Accessibility metadata is not drawn on screen: it is what a screen reader
 * (VoiceOver, …) announces. Every widget carries an `accessibilityLabel` (the
 * description announced in place of, or alongside, the widget's text) and an
 * `accessibilityRole` (what kind of thing the widget is). Both live on the root
 * `osui.common.UiComponent`, so every widget has them.
 *
 * What it demonstrates
 * --------------------
 * 1. Setting an accessibility label and role on widgets of several kinds.
 * 2. Reading them straight back — the hooks are plain property round-trips.
 * 3. That a write is a plain set: it fires no event and leaves the widget's
 *    own text untouched.
 *
 * The "Show accessibility" button prints the current label / role of every
 * widget, so the round-trip is visible from the UI thread.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object AccessibilityExample:

  private val WindowWidth  = 480
  private val WindowHeight = 420

  def main(args: Array[String]): Unit =
    println("[AccessibilityExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Accessibility Example", WindowWidth, WindowHeight)

      Label.create("Accessibility example", window, Rectangle(40, 370, 400, 28))

      // --- a small form, each widget carrying accessibility metadata -----------
      val name = TextField.create("", window, Rectangle(40, 320, 240, 24), "Your name")
      name.accessibilityLabel = "Your name"
      name.accessibilityRole = "AXTextField"

      val optIn = CheckBox.create("Receive the newsletter", window, Rectangle(40, 280, 320, 24))
      optIn.accessibilityLabel = "Receive the newsletter"
      optIn.accessibilityRole = "AXCheckBox"

      val volume = Slider.create(window, Rectangle(40, 240, 240, 24))
      volume.accessibilityLabel = "Volume"
      volume.accessibilityRole = "AXSlider"

      // The save button's title is "Save"; its accessibility label is the more
      // descriptive "Save the form", which is what a screen reader announces.
      val save = Button.create("Save", window, Rectangle(40, 180, 120, 40))
      save.accessibilityLabel = "Save the form"
      save.accessibilityRole = "AXButton"

      // --- read the hooks back (a plain property round-trip) -------------------
      def printState(): Unit =
        println("[AccessibilityExample] accessibility state:")
        println(s"  name field:    label='${name.accessibilityLabel}' role='${name.accessibilityRole}'")
        println(s"  opt-in box:    label='${optIn.accessibilityLabel}' role='${optIn.accessibilityRole}'")
        println(s"  volume slider: label='${volume.accessibilityLabel}' role='${volume.accessibilityRole}'")
        println(s"  save button:   label='${save.accessibilityLabel}' role='${save.accessibilityRole}'")

      printState()

      val show = Button.create("Show accessibility", window, Rectangle(40, 120, 200, 40))
      show.onAction(_ => printState())

      val quit = Button.create("Quit", window, Rectangle(340, 60, 100, 40))
      quit.onAction: _ =>
        println("[AccessibilityExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[AccessibilityExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[AccessibilityExample] window open — click \"Show accessibility\" " +
          "to read the hooks back, or close the window to exit"
      )

    println("[AccessibilityExample] done")