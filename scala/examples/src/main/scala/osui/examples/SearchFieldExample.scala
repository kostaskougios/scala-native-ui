package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.SearchField
import osui.ui.Ui
import osui.ui.Window

/**
 * Search field example — a search box with a live status line, showing both
 * the text-change event (as the user types) and the distinctive search-submit
 * event (when the user presses Return).
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.SearchFieldExample"
 * }}}
 *
 * A search field is a text field whose distinctive behaviour is the submit: the
 * user types a query and submits it. Both events are shown here — the text
 * change feeds a live "typing" status line, and the submit feeds a "searched"
 * status line. A programmatic write (`text = ...`) is silent, like every other
 * widget's programmatic write.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a search field with a placeholder hint.
 * 2. The text-change event (`onTextChanged`) as the user types, used here for
 *    a live status line.
 * 3. The search-submit event (`onSearch`) when the user presses Return, used
 *    here for a "searched" status line.
 * 4. Reading the current query back (`text`).
 * 5. A programmatic write (`text = ...`): silent, so the status line is
 *    reconciled by hand.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object SearchFieldExample:

  private val WindowWidth  = 560
  private val WindowHeight = 480

  def main(args: Array[String]): Unit =
    println("[SearchFieldExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Search Field Example", WindowWidth, WindowHeight)

      Label.create("Search field example", window, Rectangle(40, 420, 480, 28))

      // --- the search field itself --------------------------------------------
      Label.create("Search:", window, Rectangle(40, 380, 200, 24))
      val search = SearchField.create(window, Rectangle(40, 340, 320, 28), placeholder = "Search...")

      // --- status lines fed by the two events ----------------------------------
      val typing = Label.create("typing: (none yet)", window, Rectangle(40, 290, 480, 24))
      val searched = Label.create("searched: (none yet)", window, Rectangle(40, 250, 480, 24))

      // Text-change events: fired as the user types.
      search.onTextChanged: event =>
        typing.text = s"typing: ${event.newValue}"
        println(s"[SearchFieldExample] text -> '${event.newValue}'")

      // Search-submit events: fired when the user presses Return.
      search.onSearch: event =>
        searched.text = s"searched: ${search.text}"
        println(s"[SearchFieldExample] search submitted: '${search.text}'")

      // --- programmatic write: silent, so reconcile by hand -------------------
      val preset = Button.create("Preset 'scala'", window, Rectangle(40, 190, 200, 40))
      preset.onAction: _ =>
        search.text = "scala"
        typing.text = "typing: scala"
        println("[SearchFieldExample] programmatically set text to 'scala'")

      val quit = Button.create("Quit", window, Rectangle(400, 60, 120, 40))
      quit.onAction: _ =>
        println("[SearchFieldExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[SearchFieldExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[SearchFieldExample] window open — type in the search field and " +
          "press Return, or close the window to exit"
      )

    println("[SearchFieldExample] done")