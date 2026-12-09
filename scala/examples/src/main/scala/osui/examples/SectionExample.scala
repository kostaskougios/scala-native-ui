package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Section
import osui.ui.Ui
import osui.ui.Window

/**
 * Collapsible / disclosure section example — a container whose children are
 * shown when the section is expanded and hidden when it is collapsed.
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.SectionExample"
 * }}}
 *
 * A section is a container with a disclosure header: a chevron beside the
 * section's title. Clicking the header flips the expanded state — the children
 * are shown when expanded and hidden when collapsed — and the section reports
 * the move through a toggle event, the same event a check box fires. A freshly
 * created section is expanded; the "Advanced" section here starts collapsed.
 *
 * The section fires a toggle event only for a user-driven header click; a
 * programmatic `setExpanded` is silent. The event handling here belongs to the
 * two sections (each reports its expand / collapse to a status label) and the
 * buttons around them.
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards; the
 * disclosure header is the top strip of each section and the children live
 * below it.
 */
object SectionExample:

  private val WindowWidth  = 560
  private val WindowHeight = 560

  def main(args: Array[String]): Unit =
    println("[SectionExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Section Example", WindowWidth, WindowHeight)

      Label.create("Collapsible sections example", window, Rectangle(40, 510, 480, 28))

      // A status label reports which section was expanded or collapsed.
      val status = Label.create("", window, Rectangle(40, 90, 480, 24))

      // --- the first section: expanded, with its children shown -------------
      // The section is placed in the window; its bounds are window-relative.
      val details = Section.create("Details", window, Rectangle(40, 320, 480, 160))
      // The children are parented into the section and live below its header;
      // a freshly created section is expanded, so they are shown.
      Label.create("These children are visible.", details, Rectangle(20, 100, 440, 24))
      Label.create("Click the header to collapse the section.", details, Rectangle(20, 60, 440, 24))
      details.onStateChanged: e =>
        status.text =
          if e.newState.isTicked then "Details expanded" else "Details collapsed"
        println(s"[SectionExample] details -> ${e.newState}")

      // --- the second section: collapsed, with its children hidden ----------
      // A section created collapsed starts with its children hidden; expanding
      // it reveals them.
      val advanced = Section.create("Advanced", window, Rectangle(40, 150, 480, 150), expanded = false)
      Label.create("These children are hidden until expanded.", advanced, Rectangle(20, 90, 440, 24))
      Label.create("Click the header to expand the section.", advanced, Rectangle(20, 50, 440, 24))
      advanced.onStateChanged: e =>
        status.text =
          if e.newState.isTicked then "Advanced expanded" else "Advanced collapsed"
        println(s"[SectionExample] advanced -> ${e.newState}")

      // --- the controls: event handling around the sections -----------------
      val quit = Button.create("Quit", window, Rectangle(400, 30, 140, 40))
      quit.onAction: _ =>
        println("[SectionExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[SectionExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[SectionExample] window open — click a section's header to expand or " +
          "collapse it, or close the window to exit"
      )

    println("[SectionExample] done")