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
 * Verifies the JNI-backed screens against a real AppKit environment: the
 * enumeration (every screen reports a usable frame and scale factor), the
 * main-screen bookkeeping, the window's own screen (a window reports the
 * screen it is on, and the screen follows the window as it moves between
 * screens), and disposal leaving the window reporting no screen.
 *
 * A screen is an environment fact, not a widget, so there is no event path
 * to exercise; the suite still runs against the OS-neutral `osui.ui` API and
 * is pinned onto one dedicated UI thread because AppKit is not thread-safe;
 * throwables are rethrown on the test thread so failures are never silently
 * swallowed. The enumeration assertions are written so they hold on a machine
 * with any number of screens (including none).
 */
class ScreensSpec extends AnyFlatSpec with Matchers:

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

  "Screens" should "enumerate the connected screens" in:
    startApp()
    onUi:
      val screens = Screens.all
      // Every screen reports a usable frame and scale factor. A machine with
      // no display simply enumerates none.
      screens.foreach: s =>
        s.bounds.width should be > 0
        s.bounds.height should be > 0
        s.scaleFactor should be >= 1.0

  it should "report at most one main screen" in:
    startApp()
    onUi:
      Screens.all.count(_.isMain) should be <= 1

  it should "report the screen a window is on" in:
    startApp()
    onUi:
      val screens = Screens.all
      val win = Window.create("Screens Window Test", 320, 240)
      // A window with screens to sit on reports one of them; a machine with
      // no display reports none.
      win.screen match
        case Some(s) => screens should contain(s)
        case None    => screens shouldBe empty

  it should "follow the window as it moves between screens" in:
    startApp()
    onUi:
      val screens = Screens.all
      val win = Window.create("Screens Move Test", 320, 240)
      // A machine with two or more screens can exercise a move between them:
      // the content rect sits well inside the target screen (AppKit's frame
      // grows past the content by the title bar and borders), so the whole
      // window lands on that screen and reports it back.
      val other = screens.find(s => !win.screen.contains(s))
      other.foreach: target =>
        win.setBounds(Rectangle(target.bounds.x + 60, target.bounds.y + 60, 320, 240))
        win.screen shouldBe Some(target)

  it should "have no screen after disposal" in:
    startApp()
    onUi:
      val win = Window.create("Screens Dispose Test", 320, 240)

      win.dispose()

      win.isDisposed shouldBe true
      // The disposed window is inert: it reports no screen and does not crash.
      win.screen shouldBe None