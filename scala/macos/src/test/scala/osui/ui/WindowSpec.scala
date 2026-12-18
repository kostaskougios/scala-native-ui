package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.BeforeAndAfterEach
import org.scalatest.matchers.should.Matchers
import osui.common.Appearance
import osui.common.Point
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed top-level window: title, show/hide, bounds,
 * minimise/maximise, z-order, activation/focus and the close event.
 *
 * Written against the OS-neutral `osui.ui` API — exactly the API an
 * application uses — so it doubles as proof that the public names are
 * platform-independent.
 *
 * AppKit is not thread-safe, so every UI operation is pinned onto one
 * dedicated daemon thread and any throwable is rethrown on the test thread so
 * failures are never silently swallowed.
 */
class WindowSpec extends AnyFlatSpec with Matchers with BeforeAndAfterEach:

  override protected def afterEach(): Unit =
    try Window.closeAllForTests()
    finally super.afterEach()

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

  "Window" should "create a native window with the given title" in:
    startApp()
    onUi:
      val win = Window.create("My Window", 400, 300)
      win.title shouldBe "My Window"
      win.id should not be 0L

  it should "round-trip its title" in:
    startApp()
    onUi:
      val win = Window.create("Before", 320, 200)
      win.title = "After"
      win.title shouldBe "After"
      // `text` is the same value as the title on a window.
      win.text shouldBe "After"

  it should "create a window at the requested position" in:
    startApp()
    onUi:
      val win = Window.create("Placed", 320, 200, at = Point(120, 90))
      val b = win.bounds
      b.x shouldBe 120
      b.y shouldBe 90
      b.width shouldBe 320
      b.height shouldBe 200

  it should "report and change its bounds" in:
    startApp()
    onUi:
      val win = Window.create("Bounds", 300, 200)
      val b = win.bounds
      b.width shouldBe 300
      b.height shouldBe 200

      win.setBounds(Rectangle(50, 60, 640, 480))
      val moved = win.bounds
      moved.x shouldBe 50
      moved.y shouldBe 60
      moved.width shouldBe 640
      moved.height shouldBe 480

  it should "move and resize independently" in:
    startApp()
    onUi:
      val win = Window.create("MoveResize", 400, 300)
      val before = win.bounds

      // Move only.
      win.setBounds(before.copy(x = 33, y = 44))
      val moved = win.bounds
      moved.x shouldBe 33
      moved.y shouldBe 44
      moved.width shouldBe before.width
      moved.height shouldBe before.height

      // Resize only.
      win.setBounds(moved.copy(width = 512, height = 384))
      val resized = win.bounds
      resized.width shouldBe 512
      resized.height shouldBe 384
      resized.x shouldBe 33
      resized.y shouldBe 44

  it should "not be visible before it is opened" in:
    startApp()
    onUi:
      val win = Window.create("Hidden", 320, 200)
      win.isVisible shouldBe false

  it should "become visible on open and hidden again on hide" in:
    startApp()
    onUi:
      val win = Window.create("Toggle", 320, 200)
      win.open()
      win.isVisible shouldBe true

      win.hide()
      win.isVisible shouldBe false

      // Hiding does not destroy the window: it can be shown again.
      win.show()
      win.isVisible shouldBe true

  it should "round-trip visibility through setVisible" in:
    startApp()
    onUi:
      val win = Window.create("SetVisible", 320, 200)
      win.open()
      win.setVisible(false)
      win.isVisible shouldBe false
      win.setVisible(true)
      win.isVisible shouldBe true

  it should "minimise and deminimise" in:
    startApp()
    onUi:
      val win = Window.create("Minimise", 320, 200)
      win.open()

      win.isMinimized shouldBe false
      win.minimize()
      win.isMinimized shouldBe true

      win.deminimize()
      win.isMinimized shouldBe false

  it should "maximise and restore, preserving the frame it had" in:
    startApp()
    onUi:
      val win = Window.create("Maximise", 300, 200)
      win.open()
      val before = win.bounds

      win.isMaximized shouldBe false
      win.maximize()
      win.isMaximized shouldBe true
      // Zooming must not lose the original geometry.
      win.bounds.width should be > before.width

      // Zoom toggles: a second call restores the previous frame.
      win.maximize()
      win.isMaximized shouldBe false
      val restored = win.bounds
      restored.width shouldBe before.width
      restored.height shouldBe before.height

  it should "report and change its focusability" in:
    startApp()
    onUi:
      val win = Window.create("Focusable", 320, 200)
      win.isFocusable shouldBe true
      win.setFocusable(false)
      win.isFocusable shouldBe false
      win.setFocusable(true)
      win.isFocusable shouldBe true

  it should "activate without error and keep the window visible" in:
    startApp()
    onUi:
      val win = Window.create("Activate", 320, 200)
      win.open()
      win.isVisible shouldBe true

      // Whether the OS grants activation is a policy decision, not something
      // the bridge controls: a process launched in the background may be
      // denied focus (recent macOS refuses it outright), so `isActive` is
      // reported as the OS states it and is deliberately not asserted here.
      // What activate() must guarantee is that the window survives the call,
      // stays on screen, and that repeat calls are safe.
      win.activate()
      win.isVisible shouldBe true
      win.activate()
      win.isVisible shouldBe true

  it should "raise and lower itself in the z-order without error" in:
    startApp()
    onUi:
      val a = Window.create("Raise A", 300, 200)
      val b = Window.create("Raise B", 300, 200)
      a.open()
      b.open()

      a.raise()
      a.isVisible shouldBe true
      a.lower()
      a.isVisible shouldBe true

      a.close()
      b.close()

  it should "notify close listeners when closed programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Close Notify", 320, 200)
      val hits = new AtomicInteger(0)
      win.onClose(() => hits.incrementAndGet())
      win.close()

      hits.get() shouldBe 1
      win.isClosed shouldBe true

  it should "close and dispose tracked windows during test cleanup" in:
    startApp()
    onUi:
      val win = Window.create("Cleanup", 320, 200)
      win.open()

      Window.closeAllForTests()

      win.isClosed shouldBe true
      win.isDisposed shouldBe true

  it should "notify every close listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Close Multi", 320, 200)
      val hits = new AtomicInteger(0)
      win.onClose(() => hits.incrementAndGet())
      win.onClose(() => hits.incrementAndGet())

      win.close()
      hits.get() shouldBe 2

      // Closing again must not re-fire the listeners.
      win.close()
      hits.get() shouldBe 2

  it should "report how many close listeners are registered" in:
    startApp()
    onUi:
      val win = Window.create("Close Count", 320, 200)
      win.closeListenerCount shouldBe 0
      val sub = win.onClose(() => ())
      win.closeListenerCount shouldBe 1
      win.offClose(sub)
      win.closeListenerCount shouldBe 0

  it should "fire a drop event carrying the dropped panel's payload" in:
    startApp()
    onUi:
      val win = Window.create("Window Drop", 320, 200)
      val fired = new AtomicInteger(0)
      val seenData = new AtomicReference[String]("")
      win.onDrop: data =>
        fired.incrementAndGet()
        seenData.set(data)

      Ui.simulateWindowDrop(win, "panel-1")

      fired.get() shouldBe 1
      seenData.get() shouldBe "panel-1"

  it should "notify every panel-drop listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Window Drop Multi", 320, 200)
      val hits = new AtomicInteger(0)
      win.onDrop(_ => hits.incrementAndGet())
      win.onDrop(_ => hits.incrementAndGet())

      Ui.simulateWindowDrop(win, "panel-1")

      hits.get() shouldBe 2

  it should "not fire panel-drop listeners for a different window" in:
    startApp()
    onUi:
      val a = Window.create("Drop Iso A", 320, 200)
      val b = Window.create("Drop Iso B", 320, 200)

      val hits = new AtomicInteger(0)
      a.onDrop(_ => hits.incrementAndGet())

      Ui.simulateWindowDrop(b, "panel-1")
      hits.get() shouldBe 0

      Ui.simulateWindowDrop(a, "panel-1")
      hits.get() shouldBe 1

  it should "report how many panel-drop listeners are registered" in:
    startApp()
    onUi:
      val win = Window.create("Drop Count", 320, 200)
      win.dropListenerCount shouldBe 0
      val sub = win.onDrop(_ => ())
      win.dropListenerCount shouldBe 1
      win.offDrop(sub)
      win.dropListenerCount shouldBe 0

  it should "track widgets added to the window" in:
    startApp()
    onUi:
      val win = Window.create("Window With Widgets", 400, 300)
      val btn = Button.create("Click", win, Rectangle(20, 60, 140, 40))
      val label = Label.create("hi", win, Rectangle(20, 150, 200, 24))
      win.open()

      win.children shouldBe empty
      win.add(btn)
      win.add(label)
      win.children should have size 2

      win.remove(btn)
      win.children should have size 1
      btn.isVisible shouldBe true

  "Window appearance" should "follow the OS by default" in:
    startApp()
    onUi:
      val win = Window.create("Appearance Default", 320, 200)
      // A fresh window follows the system; what it reports is the appearance
      // it resolves to — light or dark, whichever the OS is set to.
      win.appearance should (be(Appearance.Light) or be(Appearance.Dark))

  it should "force light and dark appearances and read them back" in:
    startApp()
    onUi:
      val win = Window.create("Appearance Force", 320, 200)
      win.appearance = Appearance.Dark
      win.appearance shouldBe Appearance.Dark
      win.appearance = Appearance.Light
      win.appearance shouldBe Appearance.Light

  it should "follow the OS again once set back to System" in:
    startApp()
    onUi:
      val win = Window.create("Appearance System", 320, 200)
      win.appearance = Appearance.Dark
      win.appearance = Appearance.System
      // Following the system: the window resolves to the OS appearance again.
      win.appearance should (be(Appearance.Light) or be(Appearance.Dark))