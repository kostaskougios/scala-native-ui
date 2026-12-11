package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed focus component: creation (no text of its own), the
 * enabled / visibility / bounds surface, and the focus events — a gain and a
 * loss each carrying the component id and the focused flag, every listener
 * notified, removal, isolation between components, and re-registration after a
 * full detach.
 *
 * The suite is written against the OS-neutral `osui.ui` API — exactly the API
 * an application uses — so it doubles as proof that the public names are
 * platform-independent.
 *
 * AppKit is not thread-safe, so every UI operation is pinned onto one dedicated
 * daemon thread and any throwable is rethrown on the test thread so failures
 * are never silently swallowed.
 *
 * The simulate helpers invoke the view's real AppKit focus hooks
 * (`becomeFirstResponder` / `resignFirstResponder`) directly (probe-verified to
 * fire synchronously with no run loop and no key window), so the real handler —
 * dispatch included — is exercised. The fire path is synchronous: by the time a
 * simulate call returns, every listener has run, so the assertions below are
 * immediate (there is nothing to await).
 */
class FocusSpec extends AnyFlatSpec with Matchers:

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
    if !latch.await(30, java.util.concurrent.TimeUnit.SECONDS) then
      throw new AssertionError("Timed out waiting for UI thread task")
    val e = error.get()
    if e != null then throw new RuntimeException(e)
    result.get().asInstanceOf[T]

  /** Boots the shared NSApplication exactly once per JVM. */
  private def startApp(): Long = onUi(Ui.start())

  "Focus" should "create a focus component inside a window" in:
    startApp()
    onUi:
      val win = Window.create("Focus Test", 320, 200)
      val f = Focus.create(win)
      f.id should not be 0L
      f.text shouldBe ""

  it should "have no text of its own" in:
    startApp()
    onUi:
      val win = Window.create("No Text Test", 320, 200)
      val f = Focus.create(win)
      f.text shouldBe ""
      f.text = "ignored"
      f.text shouldBe ""

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Bounds Test", 320, 200)
      val f = Focus.create(win, Rectangle(10, 20, 120, 30))
      val b = f.bounds
      b.width shouldBe 120
      b.height shouldBe 30

      f.setBounds(Rectangle(30, 40, 100, 50))
      val moved = f.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 100
      moved.height shouldBe 50

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Enabled Test", 320, 200)
      val f = Focus.create(win)
      f.isEnabled shouldBe true
      f.setEnabled(false)
      f.isEnabled shouldBe false
      f.setEnabled(true)
      f.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Visible Test", 320, 200)
      val f = Focus.create(win)
      f.isVisible shouldBe true
      f.setVisible(false)
      f.isVisible shouldBe false
      f.setVisible(true)
      f.isVisible shouldBe true

  it should "fire a focus-gained event carrying its component id and focused flag" in:
    startApp()
    onUi:
      val win = Window.create("Focus Gained Test", 320, 200)
      val f = Focus.create(win)

      val fired = new AtomicInteger(0)
      val seenId = new AtomicReference[Long](-1L)
      val seenFocused = new AtomicReference[Boolean](false)
      f.onFocusGained: e =>
        fired.incrementAndGet()
        seenId.set(e.componentId)
        seenFocused.set(e.focused)

      Ui.simulateFocusGained(f)

      fired.get() shouldBe 1
      seenId.get() shouldBe f.id
      seenFocused.get() shouldBe true

  it should "fire a focus-lost event carrying its component id and focused flag" in:
    startApp()
    onUi:
      val win = Window.create("Focus Lost Test", 320, 200)
      val f = Focus.create(win)

      val fired = new AtomicInteger(0)
      val seenId = new AtomicReference[Long](-1L)
      val seenFocused = new AtomicReference[Boolean](true)
      f.onFocusLost: e =>
        fired.incrementAndGet()
        seenId.set(e.componentId)
        seenFocused.set(e.focused)

      Ui.simulateFocusLost(f)

      fired.get() shouldBe 1
      seenId.get() shouldBe f.id
      seenFocused.get() shouldBe false

  it should "not fire the gained listener for a loss, nor the lost listener for a gain" in:
    startApp()
    onUi:
      val win = Window.create("Direction Test", 320, 200)
      val f = Focus.create(win)

      val gains = new AtomicInteger(0)
      val losses = new AtomicInteger(0)
      f.onFocusGained(_ => gains.incrementAndGet())
      f.onFocusLost(_ => losses.incrementAndGet())

      // A loss must not reach the gained listener ...
      Ui.simulateFocusLost(f)
      gains.get() shouldBe 0
      losses.get() shouldBe 1

      // ... and a gain must not reach the lost listener.
      Ui.simulateFocusGained(f)
      gains.get() shouldBe 1
      losses.get() shouldBe 1

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Multi Listener Test", 320, 200)
      val f = Focus.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      f.onFocusGained(_ => first.incrementAndGet())
      f.onFocusGained(_ => second.incrementAndGet())

      Ui.simulateFocusGained(f)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Off Test", 320, 200)
      val f = Focus.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = f.onFocusGained(_ => kept.incrementAndGet())
      val removedSub = f.onFocusGained(_ => removed.incrementAndGet())

      f.offFocusGained(removedSub)

      Ui.simulateFocusGained(f)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      // Detaching the last listener leaves the component reporting nothing.
      f.offFocusGained(keptSub)
      Ui.simulateFocusGained(f)
      kept.get() shouldBe 1

  it should "not fire events for a different component" in:
    startApp()
    onUi:
      val win = Window.create("Isolation Test", 320, 200)
      val a = Focus.create(win)
      val b = Focus.create(win)

      val hits = new AtomicInteger(0)
      a.onFocusGained(_ => hits.incrementAndGet())

      Ui.simulateFocusGained(b)
      hits.get() shouldBe 0

      Ui.simulateFocusGained(a)
      hits.get() shouldBe 1

  it should "re-install the native callback after the last listener is removed" in:
    startApp()
    onUi:
      val win = Window.create("Re-register Test", 320, 200)
      val f = Focus.create(win)

      val first = new AtomicInteger(0)
      val sub = f.onFocusGained(_ => first.incrementAndGet())
      Ui.simulateFocusGained(f)
      first.get() shouldBe 1

      // Detach the only listener, then register a fresh one: the native
      // callback was detached, so the fresh registration must reinstall it.
      f.offFocusGained(sub)
      val second = new AtomicInteger(0)
      f.onFocusGained(_ => second.incrementAndGet())
      Ui.simulateFocusGained(f)
      second.get() shouldBe 1
      first.get() shouldBe 1