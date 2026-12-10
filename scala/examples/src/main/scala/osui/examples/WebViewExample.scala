package osui.examples

import osui.common.Rectangle
import osui.ui.Button
import osui.ui.Label
import osui.ui.Ui
import osui.ui.WebView
import osui.ui.Window

/**
 * Web view example — a WKWebView displaying an HTML page, with a page
 * switcher, showing the web view's distinctive behaviour: the app supplies a
 * page's HTML, the toolkit renders it, and the HTML round-trips exactly (the
 * string that comes back is the string that went in).
 *
 * Run with:
 * {{{
 *   sbt "examples/runMain osui.examples.WebViewExample"
 * }}}
 *
 * A web view carries no events of its own here — it is the display half of the
 * page — so the example's interactivity comes from the buttons that replace the
 * page; a programmatic write ([[html_=`]]) is silent, like every other
 * widget's programmatic write. In a running app (this example pumps the event
 * loop) WebKit renders each page via its own deferred machinery.
 *
 * What it demonstrates
 * --------------------
 * 1. Creating a web view from a page's HTML.
 * 2. Replacing the displayed page programmatically (`html = ...`): silent, and
 *    WebKit renders the new page.
 * 3. The exact HTML round-trip (the original string is kept verbatim, since
 *    WebKit exposes no synchronous "current HTML" accessor).
 *
 * AppKit's origin is the **bottom-left** corner, so `y` grows upwards.
 */
object WebViewExample:

  private val WindowWidth  = 560
  private val WindowHeight = 560

  // Two pages to switch between: a welcome page and a slightly richer one.
  private val WelcomePage =
    """<!DOCTYPE html>
      |<html>
      |<head><title>Welcome</title></head>
      |<body style="font-family: -apple-system; padding: 24px;">
      |  <h1 style="color: #3366CC;">Hello from the web view</h1>
      |  <p>This page was supplied as an HTML string and rendered by WKWebView.</p>
      |  <p style="color: #888;">The HTML round-trips exactly: the string that
      |  comes back is the string that went in.</p>
      |</body>
      |</html>""".stripMargin

  private val RichPage =
    """<!DOCTYPE html>
      |<html>
      |<head><title>Rich</title></head>
      |<body style="font-family: -apple-system; padding: 24px; background: #F4F6F8;">
      |  <h1 style="color: #CC6633;">A richer page</h1>
      |  <ul>
      |    <li>Colours and styles render natively.</li>
      |    <li>Lists, headings and paragraphs all work.</li>
      |    <li>Switching pages is a silent programmatic write.</li>
      |  </ul>
      |  <p style="color: #888;">Unicode renders too: héllo — 世界 ✅</p>
      |</body>
      |</html>""".stripMargin

  def main(args: Array[String]): Unit =
    println("[WebViewExample] starting native application...")

    Ui.runAppInteractive:
      val window = Window.create("Web View Example", WindowWidth, WindowHeight)

      Label.create("Web view example", window, Rectangle(40, 510, 480, 28))

      // --- the web view itself -------------------------------------------------
      // The page starts as the welcome page; its HTML round-trips exactly, so
      // the app always sees back the string it set.
      val view = WebView.create(WelcomePage, window, Rectangle(20, 60, 520, 440))

      // --- page switcher: replacing the page is silent --------------------------
      val showRich = Button.create("Show rich page", window, Rectangle(40, 16, 160, 36))
      showRich.onAction: _ =>
        view.html = RichPage
        println("[WebViewExample] switched to the rich page (silent write)")

      val showWelcome = Button.create("Show welcome", window, Rectangle(220, 16, 160, 36))
      showWelcome.onAction: _ =>
        view.html = WelcomePage
        println("[WebViewExample] switched back to the welcome page (silent write)")

      val quit = Button.create("Quit", window, Rectangle(400, 16, 120, 36))
      quit.onAction: _ =>
        println("[WebViewExample] Quit clicked, closing window")
        window.close()

      window.onClose: () =>
        println("[WebViewExample] window closed")
        Ui.requestStop()

      window.open()
      println(
        "[WebViewExample] window open — switch pages with the buttons, " +
          "or close the window to exit"
      )

    println("[WebViewExample] done")