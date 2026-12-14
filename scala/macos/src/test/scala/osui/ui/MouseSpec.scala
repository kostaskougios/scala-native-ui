package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.KeyModifiers
import osui.common.MouseButton
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed mouse component: creation (no text of its own),
 * the enabled / visibility / bounds surface, and the mouse events — a press,
 * a release, a move and a drag each carrying the component id, the point
 * local to the widget, the button, the click count and the modifier bitmask;
 * the button derived from the event's kind; a drop carrying the payload's
 * text; every listener notified; removal; isolation between gestures and
 * between mice; and re-registration after a full detach.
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
 * `mouseDown:` / `mouseUp:` / `mouseMoved:` / `mouseDragged:` directly
 * (probe-verified to fire synchronously with no run loop and no key window),
 * so the real handler — coordinate conversion, button derivation and dispatch
 * included — is exercised. The helpers take the point in the component's own
 * coordinate space and convert it onto the window for the synthesised event,
 * so the handler's window->local conversion lands exactly on the point passed
 * (probe-verified). The fire path is synchronous: by the time a simulate call
 * returns, every listener has run, so the assertions below are immediate
 * (there is nothing to await).
 */
class MouseSpec extends AnyFlatSpec with Matchers:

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

  "Mouse" should "create a mouse component inside a window" in:
    startApp()
    onUi:
      val win = Window.create("Mouse Test", 320, 200)
      val mouse = Mouse.create(win)
      mouse.id should not be 0L
      mouse.text shouldBe ""

  it should "have no text of its own" in:
    startApp()
    onUi:
      val win = Window.create("No Text Test", 320, 200)
      val mouse = Mouse.create(win)
      mouse.text shouldBe ""
      mouse.text = "ignored"
      mouse.text shouldBe ""

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Bounds Test", 320, 200)
      val mouse = Mouse.create(win, Rectangle(10, 20, 120, 30))
      val b = mouse.bounds
      b.width shouldBe 120
      b.height shouldBe 30

      mouse.setBounds(Rectangle(30, 40, 100, 50))
      val moved = mouse.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 100
      moved.height shouldBe 50

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Enabled Test", 320, 200)
      val mouse = Mouse.create(win)
      mouse.isEnabled shouldBe true
      mouse.setEnabled(false)
      mouse.isEnabled shouldBe false
      mouse.setEnabled(true)
      mouse.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Visible Test", 320, 200)
      val mouse = Mouse.create(win)
      mouse.isVisible shouldBe true
      mouse.setVisible(false)
      mouse.isVisible shouldBe false
      mouse.setVisible(true)
      mouse.isVisible shouldBe true

  it should "fire a press event carrying its component id, local point, button, click count and modifiers" in:
    startApp()
    onUi:
      val win = Window.create("Mouse Press Test", 320, 200)
      val mouse = Mouse.create(win, Rectangle(20, 20, 200, 120))

      val fired = new AtomicInteger(0)
      val seenId = new AtomicReference[Long](-1L)
      val seenX = new AtomicReference[Double](-1)
      val seenY = new AtomicReference[Double](-1)
      val seenButton = new AtomicReference[MouseButton](null)
      val seenClicks = new AtomicReference[Int](-1)
      val seenMods = new AtomicReference[Int](-1)
      mouse.onMousePress: e =>
        fired.incrementAndGet()
        seenId.set(e.componentId)
        seenX.set(e.x)
        seenY.set(e.y)
        seenButton.set(e.button)
        seenClicks.set(e.clickCount)
        seenMods.set(e.modifiers)

      // Press at (10, 20) in the mouse's own coordinate space, one click, no
      // modifiers. The event reports the point local to the widget — the
      // helper converted it onto the window and the real handler converted it
      // back, so the round-trip lands exactly on the point passed.
      Ui.simulateMousePress(mouse, 10, 20, MouseButton.Left, 1, 0)

      fired.get() shouldBe 1
      seenId.get() shouldBe mouse.id
      seenX.get() shouldBe 10.0
      seenY.get() shouldBe 20.0
      seenButton.get() shouldBe MouseButton.Left
      seenClicks.get() shouldBe 1
      seenMods.get() shouldBe 0

  it should "fire a release event" in:
    startApp()
    onUi:
      val win = Window.create("Mouse Release Test", 320, 200)
      val mouse = Mouse.create(win)

      val fired = new AtomicInteger(0)
      val seenX = new AtomicReference[Double](-1)
      val seenY = new AtomicReference[Double](-1)
      mouse.onMouseRelease: e =>
        fired.incrementAndGet()
        seenX.set(e.x)
        seenY.set(e.y)

      Ui.simulateMouseRelease(mouse, 30.5, 40.25, MouseButton.Left, 1, 0)

      fired.get() shouldBe 1
      // Fractional coordinates round-trip exactly too.
      seenX.get() shouldBe 30.5
      seenY.get() shouldBe 40.25

  it should "fire a move event" in:
    startApp()
    onUi:
      val win = Window.create("Mouse Move Test", 320, 200)
      val mouse = Mouse.create(win)

      val fired = new AtomicInteger(0)
      val seenX = new AtomicReference[Double](-1)
      val seenY = new AtomicReference[Double](-1)
      mouse.onMouseMove: e =>
        fired.incrementAndGet()
        seenX.set(e.x)
        seenY.set(e.y)

      Ui.simulateMouseMove(mouse, 7, 8, 0)

      fired.get() shouldBe 1
      seenX.get() shouldBe 7.0
      seenY.get() shouldBe 8.0

  it should "fire a drag event" in:
    startApp()
    onUi:
      val win = Window.create("Mouse Drag Test", 320, 200)
      val mouse = Mouse.create(win)

      val fired = new AtomicInteger(0)
      val seenX = new AtomicReference[Double](-1)
      val seenY = new AtomicReference[Double](-1)
      val seenButton = new AtomicReference[MouseButton](null)
      mouse.onMouseDrag: e =>
        fired.incrementAndGet()
        seenX.set(e.x)
        seenY.set(e.y)
        seenButton.set(e.button)

      Ui.simulateMouseDrag(mouse, 11, 12, MouseButton.Left, 0)

      fired.get() shouldBe 1
      seenX.get() shouldBe 11.0
      seenY.get() shouldBe 12.0
      seenButton.get() shouldBe MouseButton.Left

  it should "derive the button from the event's kind" in:
    startApp()
    onUi:
      val win = Window.create("Button Test", 320, 200)
      val mouse = Mouse.create(win)

      val seen = new AtomicReference[MouseButton](null)
      mouse.onMousePress(e => seen.set(e.button))

      // A synthesised right-mouse-down reports buttonNumber 0 (the factory
      // has no button parameter), so the button must come from the event's
      // kind — each of the three buttons round-trips.
      Ui.simulateMousePress(mouse, 5, 5, MouseButton.Right, 1, 0)
      seen.get() shouldBe MouseButton.Right

      Ui.simulateMousePress(mouse, 5, 5, MouseButton.Other, 1, 0)
      seen.get() shouldBe MouseButton.Other

      Ui.simulateMousePress(mouse, 5, 5, MouseButton.Left, 1, 0)
      seen.get() shouldBe MouseButton.Left

  it should "report the modifier keys held for a gesture" in:
    startApp()
    onUi:
      val win = Window.create("Gesture Modifiers Test", 320, 200)
      val mouse = Mouse.create(win)

      val seenMods = new AtomicReference[Int](-1)
      mouse.onMousePress(e => seenMods.set(e.modifiers))

      // Command + Shift held (the bits are stable across platforms).
      Ui.simulateMousePress(mouse, 5, 5, MouseButton.Left, 1,
        KeyModifiers.Meta | KeyModifiers.Shift)

      seenMods.get() shouldBe (KeyModifiers.Meta | KeyModifiers.Shift)
      (seenMods.get() & KeyModifiers.Meta) should not be 0
      (seenMods.get() & KeyModifiers.Shift) should not be 0
      (seenMods.get() & KeyModifiers.Control) shouldBe 0

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Multi Listener Test", 320, 200)
      val mouse = Mouse.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      mouse.onMousePress(_ => first.incrementAndGet())
      mouse.onMousePress(_ => second.incrementAndGet())

      Ui.simulateMousePress(mouse, 5, 5, MouseButton.Left, 1, 0)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "not fire the press listener for a release, nor the release listener for a press" in:
    startApp()
    onUi:
      val win = Window.create("Gesture Isolation Test", 320, 200)
      val mouse = Mouse.create(win)

      val presses = new AtomicInteger(0)
      val releases = new AtomicInteger(0)
      mouse.onMousePress(_ => presses.incrementAndGet())
      mouse.onMouseRelease(_ => releases.incrementAndGet())

      // A release must not reach the press listener ...
      Ui.simulateMouseRelease(mouse, 5, 5, MouseButton.Left, 1, 0)
      presses.get() shouldBe 0
      releases.get() shouldBe 1

      // ... and a press must not reach the release listener.
      Ui.simulateMousePress(mouse, 5, 5, MouseButton.Left, 1, 0)
      presses.get() shouldBe 1
      releases.get() shouldBe 1

  it should "keep move, drag and drop listeners isolated from the other gestures" in:
    startApp()
    onUi:
      val win = Window.create("Gesture Family Test", 320, 200)
      val mouse = Mouse.create(win)

      val moves = new AtomicInteger(0)
      val drags = new AtomicInteger(0)
      val drops = new AtomicInteger(0)
      mouse.onMouseMove(_ => moves.incrementAndGet())
      mouse.onMouseDrag(_ => drags.incrementAndGet())
      mouse.onDragDrop(_ => drops.incrementAndGet())

      // A drag must not reach the move listener ...
      Ui.simulateMouseDrag(mouse, 6, 6, MouseButton.Left, 0)
      moves.get() shouldBe 0
      drags.get() shouldBe 1

      // ... and a move must not reach the drag listener.
      Ui.simulateMouseMove(mouse, 7, 7, 0)
      moves.get() shouldBe 1
      drags.get() shouldBe 1

      // A drop reaches the drop listener only.
      Ui.simulateDrop(mouse, "payload")
      drops.get() shouldBe 1
      moves.get() shouldBe 1
      drags.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Off Test", 320, 200)
      val mouse = Mouse.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = mouse.onMousePress(_ => kept.incrementAndGet())
      val removedSub = mouse.onMousePress(_ => removed.incrementAndGet())

      mouse.offMousePress(removedSub)

      Ui.simulateMousePress(mouse, 5, 5, MouseButton.Left, 1, 0)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      // Detaching the last listener leaves the mouse reporting nothing.
      mouse.offMousePress(keptSub)
      Ui.simulateMousePress(mouse, 5, 5, MouseButton.Left, 1, 0)
      kept.get() shouldBe 1

  it should "not fire events for a different mouse" in:
    startApp()
    onUi:
      val win = Window.create("Isolation Test", 320, 200)
      val a = Mouse.create(win)
      val b = Mouse.create(win)

      val hits = new AtomicInteger(0)
      a.onMousePress(_ => hits.incrementAndGet())

      Ui.simulateMousePress(b, 5, 5, MouseButton.Left, 1, 0)
      hits.get() shouldBe 0

      Ui.simulateMousePress(a, 5, 5, MouseButton.Left, 1, 0)
      hits.get() shouldBe 1

  it should "re-install the native callback after the last listener is removed" in:
    startApp()
    onUi:
      val win = Window.create("Re-register Test", 320, 200)
      val mouse = Mouse.create(win)

      val first = new AtomicInteger(0)
      val sub = mouse.onMousePress(_ => first.incrementAndGet())
      Ui.simulateMousePress(mouse, 5, 5, MouseButton.Left, 1, 0)
      first.get() shouldBe 1

      // Detach the only listener, then register a fresh one: the native
      // callback was detached, so the fresh registration must reinstall it.
      mouse.offMousePress(sub)
      val second = new AtomicInteger(0)
      mouse.onMousePress(_ => second.incrementAndGet())
      Ui.simulateMousePress(mouse, 5, 5, MouseButton.Left, 1, 0)
      second.get() shouldBe 1
      first.get() shouldBe 1

  it should "fire a drop event carrying the dropped payload's text" in:
    startApp()
    onUi:
      val win = Window.create("Drop Test", 320, 200)
      val mouse = Mouse.create(win)

      val fired = new AtomicInteger(0)
      val seenId = new AtomicReference[Long](-1L)
      val seenData = new AtomicReference[String]("")
      mouse.onDragDrop: e =>
        fired.incrementAndGet()
        seenId.set(e.componentId)
        seenData.set(e.data)

      Ui.simulateDrop(mouse, "dropped-text")

      fired.get() shouldBe 1
      seenId.get() shouldBe mouse.id
      seenData.get() shouldBe "dropped-text"

  it should "carry the drag payload while simulated drags keep reporting" in:
    startApp()
    onUi:
      val win = Window.create("Drag Payload Test", 320, 200)
      val mouse = Mouse.create(win)

      // No payload by default: drags are not sessions.
      mouse.dragPayload shouldBe ""

      val drags = new AtomicInteger(0)
      mouse.onMouseDrag(_ => drags.incrementAndGet())

      mouse.setDragPayload("panel-1")
      mouse.dragPayload shouldBe "panel-1"

      // A simulated drag synthesises an event with window number 0, so the
      // drag-session gate keeps it reporting the gesture as before.
      Ui.simulateMouseDrag(mouse, 6, 6, MouseButton.Left, 0)
      drags.get() shouldBe 1

      // An empty payload clears it again.
      mouse.setDragPayload("")
      mouse.dragPayload shouldBe ""