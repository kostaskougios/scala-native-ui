package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed scrollable viewport against a real AppKit scroll
 * surface: creation attached to a window, the content bookkeeping (a viewport
 * holds at most one piece of content — writing content again replaces the
 * piece already there, and re-writing the same one keeps a single copy), the
 * viewport's own visibility round-trip, coexistence with other widgets in one
 * window, and disposal leaving the viewport inert.
 *
 * A viewport fires no events of its own — scrolling is a view action, not a
 * user gesture the viewport reports — so there is no event path to exercise.
 * The suite still runs against the OS-neutral `osui.ui` API and is pinned onto
 * one dedicated UI thread because AppKit is not thread-safe; throwables are
 * rethrown on the test thread so failures are never silently swallowed.
 */
class ViewportSpec extends AnyFlatSpec with Matchers:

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

  "Viewport" should "create a native viewport attached to a window" in:
    startApp()
    onUi:
      val win = Window.create("Viewport Test", 320, 240)
      val viewport = Viewport.create(win)
      viewport.id should not be 0L
      // A fresh viewport holds no content.
      viewport.content shouldBe None

  it should "adopt content and report it back" in:
    startApp()
    onUi:
      val win = Window.create("Viewport Content Test", 320, 240)
      val viewport = Viewport.create(win)
      val content = Panel.create(win, Rectangle(0, 0, 200, 400))

      viewport.content = content
      viewport.content shouldBe Some(content)

  it should "replace the content it already holds" in:
    startApp()
    onUi:
      val win = Window.create("Viewport Replace Test", 320, 240)
      val viewport = Viewport.create(win)
      val a = Panel.create(win, Rectangle(0, 0, 200, 400))
      val b = Panel.create(win, Rectangle(0, 0, 200, 400))

      viewport.content = a
      viewport.content shouldBe Some(a)

      // A viewport holds at most one piece of content: writing `b` drops `a`.
      viewport.content = b
      viewport.content shouldBe Some(b)

  it should "keep a single content when the same one is adopted twice" in:
    startApp()
    onUi:
      val win = Window.create("Viewport Readopt Test", 320, 240)
      val viewport = Viewport.create(win)
      val content = Panel.create(win, Rectangle(0, 0, 200, 400))

      viewport.content = content
      viewport.content = content
      viewport.content shouldBe Some(content)

  it should "report and change its own visibility" in:
    startApp()
    onUi:
      val win = Window.create("Viewport Visible Test", 320, 240)
      val viewport = Viewport.create(win)
      viewport.isVisible shouldBe true
      viewport.setVisible(false)
      viewport.isVisible shouldBe false
      viewport.setVisible(true)
      viewport.isVisible shouldBe true

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Viewport MixedWidgets Test", 320, 360)
      val viewport = Viewport.create(win)
      val button = Button.create("Go", win, Rectangle(20, 200, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 160, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 120, 200, 24))

      viewport.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L

      // The viewport's content is independent of the other widgets.
      val content = Panel.create(win, Rectangle(0, 0, 200, 400))
      viewport.content = content
      viewport.content shouldBe Some(content)

  it should "become inert after disposal" in:
    startApp()
    onUi:
      val win = Window.create("Viewport Dispose Test", 320, 240)
      val viewport = Viewport.create(win)
      val content = Panel.create(win, Rectangle(0, 0, 200, 400))
      viewport.content = content

      viewport.dispose()

      viewport.isDisposed shouldBe true
      // The disposed viewport is inert: reading it back does not crash and it
      // reports itself hidden.
      viewport.isVisible shouldBe false