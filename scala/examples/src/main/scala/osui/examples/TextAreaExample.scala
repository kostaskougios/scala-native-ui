package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.TextArea
import osui.ui.Ui
import osui.ui.Window

/**
 * Text area example — a scrollable multi-line editor with a live counter,
 * showing event handling for long-form text input.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.TextAreaExample"
 * }}}
 *
 * The long-form sibling of [[TextFieldExample]]: same text-change contract,
 * but the content wraps to the widget's width and scrolls once it outgrows
 * the frame.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a multi-line text area with initial content.
 * 2. Reacting to every edit via `onTextChanged`, which carries both the old
 *    and the new value — used here for a live line/character counter.
 * 3. Scrolling: "Fill 30 lines" appends content until the area overflows,
 *    at which point the vertical scroller becomes usable.
 * 4. Making the area read-only (`setEditable(false)`) mid-session.
 * 5. The silent-write contract: programmatic writes do not fire events, so
 *    the counter is refreshed by hand after them.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object TextAreaExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[TextAreaExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Text Area Example", WindowWidth, WindowHeight)

      val heading = Label.create("Text area example", window, Rectangle(40, 430, 480, 28))

      // --- 1. a multi-line editor with some starting content ----------------
      val area = TextArea.create(
        "Type here...\nEvery edit updates the counter below.",
        window,
        Rectangle(40, 200, 480, 200)
      )

      // --- 2. live counter, fed by every text change -------------------------
      val counter = Label.create("lines, characters", window, Rectangle(40, 165, 320, 24))
      var edits = 0
      def refreshCounter(): Unit =
        val text = area.text
        val lines = if text.isEmpty then 0 else text.split("\n", -1).length
        counter.text = s"$lines lines, ${text.length} characters"
      area.onTextChanged: event =>
        edits += 1
        refreshCounter()
        println(
          s"[TextAreaExample] edit #$edits: ${event.oldValue.length} -> " +
            s"${event.newValue.length} characters"
        )
      // The area starts with content, so make the counter truthful at once.
      refreshCounter()

      // --- 3. fill the area until it scrolls ---------------------------------
      val fill = Button.create("Fill 30 lines", window, Rectangle(40, 100, 150, 40))
      fill.onAction: _ =>
        // A programmatic write is deliberately silent (no text-change event),
        // so the counter is refreshed by hand — the same contract the text
        // field example keeps. The area now overflows and scrolls.
        val more = (1 to 30).map(i => s"Appended line $i").mkString("\n")
        area.text = area.text + "\n" + more
        refreshCounter()
        println("[TextAreaExample] appended 30 lines programmatically (no events expected)")

      // --- 4. toggle read-only ------------------------------------------------
      var readOnly = false
      val lockButton = Button.create("Make Read-only", window, Rectangle(210, 100, 170, 40))
      lockButton.onAction: event =>
        readOnly = !readOnly
        area.setEditable(!readOnly)
        lockButton.text = if readOnly then "Make Editable" else "Make Read-only"
        println(
          s"[TextAreaExample] '${event.actionName}' -> editable=${area.isEditable}"
        )

      // --- 5. submit reads the area -------------------------------------------
      val submit = Button.create("Submit", window, Rectangle(400, 100, 100, 40))
      submit.onAction: event =>
        val typed = area.text
        println(
          s"[TextAreaExample] '${event.actionName}' read " +
            s"${typed.split("\n", -1).length} lines from the area"
        )

      val quit = Button.create("Quit", window, Rectangle(40, 40, 120, 40))
      quit.onAction: _ =>
        println("[TextAreaExample] closing")
        window.close()

      window.onClose: () =>
        println("[TextAreaExample] window closed")
        Ui.requestStop()

      window.open()
      println("[TextAreaExample] window open — type in the area, or close to exit")

    println("[TextAreaExample] done")