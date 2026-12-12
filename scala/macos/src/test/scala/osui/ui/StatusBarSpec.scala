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
 * Verifies the JNI-backed status bar against a real AppKit composite widget: a
 * strip attached to a window, the message round-trip, the bar's own visibility
 * round-trip, coexistence with other widgets in one window, and disposal leaving
 * the bar inert.
 *
 * A status bar fires no events of its own — the message is a silent,
 * programmatic write — so there is no event path to exercise. The suite still
 * runs against the OS-neutral `osui.ui` API and is pinned onto one dedicated UI
 * thread because AppKit is not thread-safe; throwables are rethrown on the test
 * thread so failures are never silently swallowed.
 */
class StatusBarSpec extends AnyFlatSpec with Matchers:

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

  "StatusBar" should "create a native status bar attached to a window" in:
    startApp()
    onUi:
      val win = Window.create("StatusBar Test", 320, 240)
      val bar = StatusBar.create(win)
      bar.id should not be 0L
      // A fresh bar carries no message.
      bar.message shouldBe ""

  it should "round-trip the message" in:
    startApp()
    onUi:
      val win = Window.create("StatusBar Message Test", 320, 240)
      val bar = StatusBar.create(win)
      bar.message = "Ready"
      bar.message shouldBe "Ready"
      bar.message = "Done…"
      bar.message shouldBe "Done…"

  it should "report and change its own visibility" in:
    startApp()
    onUi:
      val win = Window.create("StatusBar Visible Test", 320, 240)
      val bar = StatusBar.create(win)
      bar.isVisible shouldBe true
      bar.setVisible(false)
      bar.isVisible shouldBe false
      bar.setVisible(true)
      bar.isVisible shouldBe true

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("StatusBar MixedWidgets Test", 320, 360)
      val bar = StatusBar.create(win)
      val button = Button.create("Go", win, Rectangle(20, 200, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 160, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 120, 200, 24))

      bar.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L
      // The bar's message is independent of the other widgets.
      bar.message = "coexisting"
      bar.message shouldBe "coexisting"

  it should "become inert after disposal" in:
    startApp()
    onUi:
      val win = Window.create("StatusBar Dispose Test", 320, 240)
      val bar = StatusBar.create(win)
      bar.message = "bye"

      bar.dispose()

      bar.isDisposed shouldBe true
      // The disposed bar is inert: reading it back does not crash and it reports
      // itself hidden.
      bar.isVisible shouldBe false
      bar.message shouldBe ""