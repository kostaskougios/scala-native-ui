package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.KeyModifiers
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed keyboard component: creation (no text of its own),
 * the enabled / visibility / bounds surface, and the key events — a key-down
 * and a key-up carrying the component id, the key text, the hardware keycode
 * and the modifier bitmask, every listener notified, removal, isolation
 * between keyboards, re-registration after a full detach, and shortcut
 * modifiers.
 *
 * The suite is written against the OS-neutral `osui.ui` API — exactly the API
 * an application uses — so it doubles as proof that the public names are
 * platform-independent.
 *
 * AppKit is not thread-safe, so every UI operation is pinned onto one
 * dedicated daemon thread and any throwable is rethrown on the test thread so
 * failures are never silently swallowed.
 *
 * The simulate helpers synthesise a real `NSEvent` and invoke the view's
 * `keyDown:` / `keyUp:` directly (probe-verified to fire synchronously with no
 * run loop and no key window), so the real handler — extraction and dispatch
 * included — is exercised. The fire path is synchronous: by the time a
 * simulate call returns, every listener has run, so the assertions below are
 * immediate (there is nothing to await).
 */
class KeyboardSpec extends AnyFlatSpec with Matchers:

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

  "Keyboard" should "create a keyboard component inside a window" in:
    startApp()
    onUi:
      val win = Window.create("Keyboard Test", 320, 200)
      val kb = Keyboard.create(win)
      kb.id should not be 0L
      kb.text shouldBe ""

  it should "have no text of its own" in:
    startApp()
    onUi:
      val win = Window.create("No Text Test", 320, 200)
      val kb = Keyboard.create(win)
      kb.text shouldBe ""
      kb.text = "ignored"
      kb.text shouldBe ""

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Bounds Test", 320, 200)
      val kb = Keyboard.create(win, Rectangle(10, 20, 120, 30))
      val b = kb.bounds
      b.width shouldBe 120
      b.height shouldBe 30

      kb.setBounds(Rectangle(30, 40, 100, 50))
      val moved = kb.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 100
      moved.height shouldBe 50

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Enabled Test", 320, 200)
      val kb = Keyboard.create(win)
      kb.isEnabled shouldBe true
      kb.setEnabled(false)
      kb.isEnabled shouldBe false
      kb.setEnabled(true)
      kb.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Visible Test", 320, 200)
      val kb = Keyboard.create(win)
      kb.isVisible shouldBe true
      kb.setVisible(false)
      kb.isVisible shouldBe false
      kb.setVisible(true)
      kb.isVisible shouldBe true

  it should "fire a key-down event carrying its component id, key, keycode and modifiers" in:
    startApp()
    onUi:
      val win = Window.create("Key Down Test", 320, 200)
      val kb = Keyboard.create(win)

      val fired = new AtomicInteger(0)
      val seenId = new AtomicReference[Long](-1L)
      val seenKey = new AtomicReference[String]("")
      val seenCode = new AtomicReference[Int](-1)
      val seenMods = new AtomicReference[Int](-1)
      kb.onKeyDown: e =>
        fired.incrementAndGet()
        seenId.set(e.componentId)
        seenKey.set(e.key)
        seenCode.set(e.keyCode)
        seenMods.set(e.modifiers)

      // keyCode 0 is the 'A' key on the US layout; no modifiers held.
      Ui.simulateKeyDown(kb, "a", 0, 0)

      fired.get() shouldBe 1
      seenId.get() shouldBe kb.id
      seenKey.get() shouldBe "a"
      seenCode.get() shouldBe 0
      seenMods.get() shouldBe 0

  it should "fire a key-up event" in:
    startApp()
    onUi:
      val win = Window.create("Key Up Test", 320, 200)
      val kb = Keyboard.create(win)

      val fired = new AtomicInteger(0)
      val seenKey = new AtomicReference[String]("")
      kb.onKeyUp: e =>
        fired.incrementAndGet()
        seenKey.set(e.key)

      Ui.simulateKeyUp(kb, "a", 0, 0)

      fired.get() shouldBe 1
      seenKey.get() shouldBe "a"

  it should "report the modifier keys held for a shortcut" in:
    startApp()
    onUi:
      val win = Window.create("Shortcut Test", 320, 200)
      val kb = Keyboard.create(win)

      val seenMods = new AtomicReference[Int](-1)
      kb.onKeyDown(e => seenMods.set(e.modifiers))

      // Command + Shift held (the bits are stable across platforms).
      Ui.simulateKeyDown(kb, "s", 1, KeyModifiers.Meta | KeyModifiers.Shift)

      seenMods.get() shouldBe (KeyModifiers.Meta | KeyModifiers.Shift)
      (seenMods.get() & KeyModifiers.Meta) should not be 0
      (seenMods.get() & KeyModifiers.Shift) should not be 0
      (seenMods.get() & KeyModifiers.Control) shouldBe 0

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Multi Listener Test", 320, 200)
      val kb = Keyboard.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      kb.onKeyDown(_ => first.incrementAndGet())
      kb.onKeyDown(_ => second.incrementAndGet())

      Ui.simulateKeyDown(kb, "a", 0, 0)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "not fire the down listener for a key-up, nor the up listener for a key-down" in:
    startApp()
    onUi:
      val win = Window.create("Direction Test", 320, 200)
      val kb = Keyboard.create(win)

      val downs = new AtomicInteger(0)
      val ups = new AtomicInteger(0)
      kb.onKeyDown(_ => downs.incrementAndGet())
      kb.onKeyUp(_ => ups.incrementAndGet())

      // A release must not reach the down listener ...
      Ui.simulateKeyUp(kb, "a", 0, 0)
      downs.get() shouldBe 0
      ups.get() shouldBe 1

      // ... and a press must not reach the up listener.
      Ui.simulateKeyDown(kb, "a", 0, 0)
      downs.get() shouldBe 1
      ups.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Off Test", 320, 200)
      val kb = Keyboard.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = kb.onKeyDown(_ => kept.incrementAndGet())
      val removedSub = kb.onKeyDown(_ => removed.incrementAndGet())

      kb.offKeyDown(removedSub)

      Ui.simulateKeyDown(kb, "a", 0, 0)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      // Detaching the last listener leaves the keyboard reporting nothing.
      kb.offKeyDown(keptSub)
      Ui.simulateKeyDown(kb, "a", 0, 0)
      kept.get() shouldBe 1

  it should "not fire events for a different keyboard" in:
    startApp()
    onUi:
      val win = Window.create("Isolation Test", 320, 200)
      val a = Keyboard.create(win)
      val b = Keyboard.create(win)

      val hits = new AtomicInteger(0)
      a.onKeyDown(_ => hits.incrementAndGet())

      Ui.simulateKeyDown(b, "a", 0, 0)
      hits.get() shouldBe 0

      Ui.simulateKeyDown(a, "a", 0, 0)
      hits.get() shouldBe 1

  it should "re-install the native callback after the last listener is removed" in:
    startApp()
    onUi:
      val win = Window.create("Re-register Test", 320, 200)
      val kb = Keyboard.create(win)

      val first = new AtomicInteger(0)
      val sub = kb.onKeyDown(_ => first.incrementAndGet())
      Ui.simulateKeyDown(kb, "a", 0, 0)
      first.get() shouldBe 1

      // Detach the only listener, then register a fresh one: the native
      // callback was detached, so the fresh registration must reinstall it.
      kb.offKeyDown(sub)
      val second = new AtomicInteger(0)
      kb.onKeyDown(_ => second.incrementAndGet())
      Ui.simulateKeyDown(kb, "a", 0, 0)
      second.get() shouldBe 1
      first.get() shouldBe 1