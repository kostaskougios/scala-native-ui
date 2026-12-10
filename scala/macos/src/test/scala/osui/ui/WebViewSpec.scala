package osui.ui

import osui.common.Rectangle
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed web view against a real AppKit WKWebView: the HTML
 * (an exact round-trip — the original string is kept verbatim, since WebKit
 * exposes no synchronous "current HTML" accessor), replacement and clearing, a
 * realistic page, BMP unicode, the empty text contract, enabled / visibility,
 * bounds, isolation between web views, and coexistence with other widgets in
 * one window.
 *
 * The web view carries no events of its own here — it is the display half of
 * the page, and the page-load completion is an asynchronous, run-loop-driven
 * notification that this bridge's synchronous, run-loop-free test model
 * deliberately leaves out — so there is no event dispatch to pin down; the
 * distinctive behaviour is the exact HTML round-trip. Writing the HTML also
 * tells WebKit to load the page (fire-and-forget): in a running app WebKit
 * renders it, and under this JVM the load is queued and never proceeds, which
 * is safe because the value round-trip does not depend on it.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class WebViewSpec extends AnyFlatSpec with Matchers:

  // A realistic page, and a unicode page (BMP only — the same characters the
  // other string-widget specs round-trip; supplementary code points are a
  // pre-existing MUTF-8 limitation across every string widget here).
  private val Page =
    "<!DOCTYPE html><html><head><title>Test</title></head>" +
      "<body><h1>Hello</h1><p class=\"greeting\">Hi there</p></body></html>"
  private val UnicodePage = "<html><body><p>héllo — 世界 ✅</p></body></html>"
  private val LongPage =
    "<html><body>" + (1 to 60).map(i => s"<p>Line $i — the quick brown fox.</p>").mkString + "</body></html>"

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "osui-test-ui")
      t.setDaemon(true)
      t
  )

  /** Run `body` on the UI thread, propagating any exception to the caller. */
  private def onUi[T](body: => T): T =
    val result = new AtomicReference[Any](null)
    val error = new AtomicReference[Throwable](null)
    val latch = new CountDownLatch(1)
    val task = new Runnable:
      def run(): Unit =
        try
          result.set(body)
        catch
          case t if NonFatal(t) => error.set(t)
        finally
          latch.countDown()
    ui.submit(task)
    if !latch.await(30, TimeUnit.SECONDS) then
      throw new AssertionError("Timed out waiting for UI thread task")
    val e = error.get()
    if e != null then throw new RuntimeException(e)
    result.get().asInstanceOf[T]

  /** Boots the shared NSApplication exactly once per JVM. */
  private def startApp(): Long = onUi(Ui.start())

  "WebView" should "create a native web view with the given html" in:
    startApp()
    onUi:
      val win = Window.create("WebView Test", 520, 400)
      val view = WebView.create(Page, win)
      view.id should not be 0L
      view.html shouldBe Page
      // A web view displays a page, not text.
      view.text shouldBe ""

  it should "create a web view with no html" in:
    startApp()
    onUi:
      val win = Window.create("WebView Empty Test", 520, 400)
      val view = WebView.create("", win)
      view.html shouldBe ""

  it should "replace its html" in:
    startApp()
    onUi:
      val win = Window.create("WebView Replace Test", 520, 400)
      val view = WebView.create(Page, win)
      view.html = UnicodePage
      view.html shouldBe UnicodePage

  it should "clear its html" in:
    startApp()
    onUi:
      val win = Window.create("WebView Clear Test", 520, 400)
      val view = WebView.create(Page, win)
      view.html = ""
      view.html shouldBe ""

  it should "round-trip a realistic page exactly" in:
    startApp()
    onUi:
      val win = Window.create("WebView Page Test", 520, 400)
      val view = WebView.create(Page, win)
      view.html shouldBe Page

  it should "round-trip a long page exactly" in:
    startApp()
    onUi:
      val win = Window.create("WebView Long Test", 520, 400)
      val view = WebView.create(LongPage, win)
      view.html shouldBe LongPage

  it should "round-trip BMP unicode exactly" in:
    startApp()
    onUi:
      val win = Window.create("WebView Unicode Test", 520, 400)
      val view = WebView.create(UnicodePage, win)
      view.html shouldBe UnicodePage

  it should "report an empty text and ignore writes to it" in:
    startApp()
    onUi:
      val win = Window.create("WebView Text Test", 520, 400)
      val view = WebView.create(Page, win)
      view.text shouldBe ""
      // There is no title to set, so a write is ignored.
      view.text = "not a title"
      view.text shouldBe ""

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("WebView Enabled Test", 520, 400)
      val view = WebView.create(Page, win)
      view.isEnabled shouldBe true
      view.setEnabled(false)
      view.isEnabled shouldBe false
      view.setEnabled(true)
      view.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("WebView Visible Test", 520, 400)
      val view = WebView.create(Page, win)
      view.isVisible shouldBe true
      view.setVisible(false)
      view.isVisible shouldBe false
      view.setVisible(true)
      view.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("WebView Bounds Test", 520, 400)
      val view = WebView.create(Page, win, Rectangle(10, 20, 300, 200))

      val b = view.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 300
      b.height shouldBe 200

      view.setBounds(Rectangle(30, 40, 320, 220))
      val moved = view.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 320
      moved.height shouldBe 220

  it should "not share html between web views" in:
    startApp()
    onUi:
      val win = Window.create("WebView Isolation Test", 520, 480)
      val a = WebView.create(Page, win, Rectangle(20, 240, 220, 160))
      val b = WebView.create(UnicodePage, win, Rectangle(260, 240, 220, 160))

      a.html = LongPage

      a.html shouldBe LongPage
      b.html shouldBe UnicodePage

  it should "round-trip its html across many replacements" in:
    startApp()
    onUi:
      val win = Window.create("WebView Seq Test", 520, 400)
      val view = WebView.create(Page, win)
      val pages = Seq(UnicodePage, LongPage, "", Page)
      pages.foreach: p =>
        view.html = p
        view.html shouldBe p
      view.html shouldBe Page

  it should "coexist with a label, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("WebView MixedWidgets Test", 520, 560)
      val view = WebView.create(Page, win, Rectangle(20, 300, 480, 200))
      val label = Label.create("status", win, Rectangle(20, 260, 480, 24))
      val button = Button.create("Go", win, Rectangle(20, 210, 160, 40))
      val box = CheckBox.create("extra", win, Rectangle(200, 210, 160, 40))

      val clicks = new AtomicInteger(0)
      button.onAction(_ => clicks.incrementAndGet())
      label.text = "ready"

      Ui.simulateClick(button)
      clicks.get() shouldBe 1

      view.html shouldBe Page
      label.text shouldBe "ready"