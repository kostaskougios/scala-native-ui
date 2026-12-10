package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed timer against a real GCD dispatch-source timer:
 * creation (stopped, interval fixed at creation), start/stop (`isRunning`, the
 * first tick a full interval after start, silence while stopped, restart), the
 * tick event (component id, every listener notified, removal, isolation
 * between timers, and the tick arriving off the UI thread), and the
 * non-positive-interval clamp.
 *
 * A timer is headless — no view, no geometry — so this suite pins the
 * periodic callback itself rather than a widget. It still runs against the
 * OS-neutral `osui.ui` API and is pinned onto one dedicated UI thread because
 * AppKit is not thread-safe (the timer itself is not AppKit, but the suite
 * shares the harness every other spec uses). Throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 *
 * Every test that starts a timer stops it before the test ends: a running
 * timer keeps ticking for the lifetime of the process, and the suite must not
 * leave one behind for the next suite.
 */
class TimerSpec extends AnyFlatSpec with Matchers:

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

  /** Wait until the latch counts down or `millis` elapse; true if it fired. */
  private def awaitTicks(latch: CountDownLatch, millis: Long): Boolean =
    latch.await(millis, TimeUnit.MILLISECONDS)

  "Timer" should "create a headless timer, stopped" in:
    startApp()
    onUi:
      val timer = Timer.create(200)
      timer.id should not be 0L
      timer.intervalMs shouldBe 200
      timer.isRunning shouldBe false

  it should "carry the interval it was created with" in:
    startApp()
    onUi:
      Timer.create(50).intervalMs shouldBe 50
      Timer.create(500).intervalMs shouldBe 500
      Timer.create(1).intervalMs shouldBe 1

  it should "not tick before it is started" in:
    startApp()
    onUi:
      val timer = Timer.create(50)
      val fired = new AtomicInteger(0)
      timer.onTick(_ => fired.incrementAndGet())
      // Several intervals pass; a stopped timer must stay silent.
      Thread.sleep(180)
      fired.get() shouldBe 0
      timer.isRunning shouldBe false

  it should "tick while running and report itself running" in:
    startApp()
    onUi:
      val timer = Timer.create(50)
      val fired = new AtomicInteger(0)
      val latch = new CountDownLatch(3)
      timer.onTick(_ =>
        fired.incrementAndGet()
        latch.countDown()
      )
      timer.start()
      timer.isRunning shouldBe true
      // Three ticks at 50 ms: a bounded wait, generous upper bound.
      awaitTicks(latch, 2000) shouldBe true
      fired.get() should be >= 3
      timer.stop()

  it should "stop ticking when stopped" in:
    startApp()
    onUi:
      val timer = Timer.create(50)
      val fired = new AtomicInteger(0)
      val latch = new CountDownLatch(1)
      timer.onTick(_ =>
        fired.incrementAndGet()
        latch.countDown()
      )
      timer.start()
      awaitTicks(latch, 2000) shouldBe true
      timer.stop()
      // Let any in-flight tick land, then several intervals must pass silently.
      Thread.sleep(20)
      val atStop = fired.get()
      atStop should be >= 1
      Thread.sleep(180)
      fired.get() shouldBe atStop
      timer.isRunning shouldBe false

  it should "restart after being stopped" in:
    startApp()
    onUi:
      val timer = Timer.create(50)
      val fired = new AtomicInteger(0)
      val first = new CountDownLatch(1)
      timer.onTick(_ =>
        fired.incrementAndGet()
        first.countDown()
      )
      timer.start()
      awaitTicks(first, 2000) shouldBe true
      timer.stop()
      Thread.sleep(20)
      val atStop = fired.get()
      Thread.sleep(120)
      fired.get() shouldBe atStop   // silent while stopped
      // A second start ticks again (the suspend/resume pairing stays balanced).
      val second = new CountDownLatch(1)
      timer.onTick(_ => second.countDown())
      timer.start()
      awaitTicks(second, 2000) shouldBe true
      fired.get() should be > atStop
      timer.stop()

  it should "fire a tick event carrying its component id" in:
    startApp()
    onUi:
      val timer = Timer.create(50)
      val latch = new CountDownLatch(1)
      val seen = new AtomicReference[Long](-1L)
      timer.onTick: e =>
        seen.set(e.componentId)
        latch.countDown()
      timer.start()
      awaitTicks(latch, 2000) shouldBe true
      timer.stop()
      seen.get() shouldBe timer.id

  it should "fire the tick off the UI thread" in:
    startApp()
    onUi:
      val uiThreadName = Thread.currentThread().getName
      val timer = Timer.create(50)
      val latch = new CountDownLatch(1)
      val onUiThread = new AtomicReference[Boolean](true)
      timer.onTick(_ =>
        onUiThread.set(Thread.currentThread().getName == uiThreadName)
        latch.countDown()
      )
      timer.start()
      awaitTicks(latch, 2000) shouldBe true
      timer.stop()
      // The tick fires on the timer's own dispatch queue, not the UI thread.
      onUiThread.get() shouldBe false

  it should "notify every registered listener on each tick" in:
    startApp()
    onUi:
      val timer = Timer.create(50)
      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      val latch = new CountDownLatch(3)
      timer.onTick(_ =>
        first.incrementAndGet()
        latch.countDown()
      )
      timer.onTick(_ => second.incrementAndGet())
      timer.start()
      awaitTicks(latch, 2000) shouldBe true
      // The fan-out is synchronous on the tick's thread; let the last tick
      // finish so both counts settle.
      Thread.sleep(60)
      first.get() should be >= 3
      second.get() should be >= 3
      timer.stop()

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val timer = Timer.create(50)
      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val latch = new CountDownLatch(2)
      val keptSub = timer.onTick(_ =>
        kept.incrementAndGet()
        latch.countDown()
      )
      val removedSub = timer.onTick(_ => removed.incrementAndGet())
      timer.offTick(removedSub)
      timer.start()
      awaitTicks(latch, 2000) shouldBe true
      timer.stop()
      kept.get() should be >= 2
      removed.get() shouldBe 0
      // Detaching the last listener does not stop the timer: it keeps
      // running, it just notifies nobody.
      timer.start()
      timer.offTick(keptSub)
      timer.isRunning shouldBe true
      timer.stop()
      timer.isRunning shouldBe false
      // The native callback was detached; a fresh registration still ticks.
      val again = new CountDownLatch(1)
      timer.onTick(_ => again.countDown())
      timer.start()
      awaitTicks(again, 2000) shouldBe true
      timer.stop()

  it should "not fire a tick for a different timer" in:
    startApp()
    onUi:
      val a = Timer.create(50)
      val b = Timer.create(60)
      val wrong = new AtomicInteger(0)
      val ok = new AtomicInteger(0)
      val bFired = new AtomicInteger(0)
      val latch = new CountDownLatch(2)
      a.onTick: e =>
        if e.componentId == a.id then
          ok.incrementAndGet()
          latch.countDown()
        else wrong.incrementAndGet()
      b.onTick(_ => bFired.incrementAndGet())
      a.start()
      b.start()
      awaitTicks(latch, 2000) shouldBe true
      // Let b tick too, so a misrouted tick would have somewhere to come from.
      Thread.sleep(120)
      wrong.get() shouldBe 0
      ok.get() should be >= 2
      bFired.get() should be >= 2
      a.stop()
      b.stop()

  it should "be safe to start a running timer and stop a stopped one" in:
    startApp()
    onUi:
      val timer = Timer.create(50)
      val latch = new CountDownLatch(1)
      timer.onTick(_ => latch.countDown())
      // A stopped timer: stop is a no-op.
      timer.stop()
      timer.isRunning shouldBe false
      timer.start()
      timer.isRunning shouldBe true
      // A running timer: start is a no-op — and the tick still arrives (the
      // double start did not unbalance the suspend/resume pairing).
      timer.start()
      timer.isRunning shouldBe true
      awaitTicks(latch, 2000) shouldBe true
      // A running timer: stop.
      timer.stop()
      timer.isRunning shouldBe false
      // A stopped timer: stop is a no-op again.
      timer.stop()
      timer.isRunning shouldBe false
      // The pairing is still balanced: a fresh start ticks again.
      val again = new CountDownLatch(1)
      timer.onTick(_ => again.countDown())
      timer.start()
      awaitTicks(again, 2000) shouldBe true
      timer.stop()

  it should "clamp a non-positive interval to 1 ms" in:
    startApp()
    onUi:
      Timer.create(0).intervalMs shouldBe 1
      Timer.create(-5).intervalMs shouldBe 1
      // A 1 ms timer ticks fast: two ticks land within a bounded wait.
      val timer = Timer.create(0)
      val latch = new CountDownLatch(2)
      timer.onTick(_ => latch.countDown())
      timer.start()
      awaitTicks(latch, 2000) shouldBe true
      timer.stop()