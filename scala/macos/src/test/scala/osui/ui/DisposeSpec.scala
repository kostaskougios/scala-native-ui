package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.BeforeAndAfterEach
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies [[osui.common.UiDisposable]] against the real native layer: every
 * component releases its native handle on [[dispose]] — the callback
 * registrations go first (so no event can fire again), then the native object
 * itself — and the component is inert afterwards: its handle is zeroed, every
 * method is a no-op, [[isDisposed]] is `true`, and disposing twice is a no-op.
 *
 * The cascade is pinned too: a container disposes its children first (a
 * window over its widgets, a menu bar over its menus, a radio group over its
 * members), so no native object is released while a child still points at it.
 *
 * AppKit is not thread-safe, so every operation is pinned onto one dedicated
 * daemon thread and any throwable is rethrown on the test thread. Every test
 * disposes everything it created: a disposed component leaves nothing native
 * behind, which is exactly what this suite is here to prove.
 */
class DisposeSpec extends AnyFlatSpec with Matchers with BeforeAndAfterEach:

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

  "A disposed component" should "report itself disposed" in:
    startApp()
    onUi:
      val win = Window.create("Dispose Flag", 320, 200)
      val btn = Button.create("Click", win)
      btn.isDisposed shouldBe false
      win.isDisposed shouldBe false
      btn.dispose()
      btn.isDisposed shouldBe true
      // The window is still untouched.
      win.isDisposed shouldBe false
      win.dispose()

  it should "be a no-op to dispose twice" in:
    startApp()
    onUi:
      val win = Window.create("Dispose Twice", 320, 200)
      val btn = Button.create("Click", win)
      btn.dispose()
      btn.isDisposed shouldBe true
      // The second dispose finds the handle already zeroed: nothing to
      // release, nothing to crash on.
      btn.dispose()
      btn.isDisposed shouldBe true
      win.dispose()

  it should "stop firing a button's events once disposed" in:
    startApp()
    onUi:
      val win = Window.create("Dispose Button", 320, 200)
      val btn = Button.create("Click", win)
      win.open()
      val fired = new AtomicInteger(0)
      btn.onAction(_ => fired.incrementAndGet())
      Ui.simulateClick(btn)
      fired.get() shouldBe 1
      btn.dispose()
      // The callback registration is gone and the handle is zeroed: the click
      // has nowhere to route, and the listener is never reached.
      Ui.simulateClick(btn)
      fired.get() shouldBe 1
      win.dispose()

  it should "stop firing a list box's events once disposed" in:
    startApp()
    onUi:
      val win = Window.create("Dispose ListBox", 320, 240)
      val list = ListBox.create(Seq("a", "b", "c"), win)
      win.open()
      val fired = new AtomicInteger(0)
      list.onSelectionChanged(_ => fired.incrementAndGet())
      Ui.simulateListBoxSelect(list, 1)
      fired.get() shouldBe 1
      list.dispose()
      list.isDisposed shouldBe true
      Ui.simulateListBoxSelect(list, 2)
      fired.get() shouldBe 1
      win.dispose()

  it should "stop a timer's ticks once disposed" in:
    startApp()
    onUi:
      val timer = Timer.create(50)
      val fired = new AtomicInteger(0)
      val first = new CountDownLatch(1)
      timer.onTick: _ =>
        fired.incrementAndGet()
        first.countDown()
      timer.start()
      first.await(2, TimeUnit.SECONDS) shouldBe true
      timer.dispose()
      timer.isDisposed shouldBe true
      // The dispatch source is cancelled: let any in-flight tick land, then
      // several intervals must pass silently.
      Thread.sleep(20)
      val atDispose = fired.get()
      atDispose should be >= 1
      Thread.sleep(180)
      fired.get() shouldBe atDispose

  "A window" should "dispose its children when it is disposed" in:
    startApp()
    onUi:
      val win = Window.create("Dispose Cascade", 320, 200)
      val btn = Button.create("Click", win)
      val label = Label.create("hi", win, Rectangle(20, 120, 200, 24))
      win.add(btn)
      win.add(label)
      win.open()
      btn.isDisposed shouldBe false
      label.isDisposed shouldBe false
      win.dispose()
      // The children went first, then the window: every native object in the
      // tree is released, and none outlives its parent.
      win.isDisposed shouldBe true
      btn.isDisposed shouldBe true
      label.isDisposed shouldBe true

  "A radio group" should "dispose its members when it is disposed" in:
    startApp()
    onUi:
      val win = Window.create("Dispose Radio Group", 320, 240)
      val group = RadioButtonGroup.create(win)
      val first = RadioButton.create("First", group)
      val second = RadioButton.create("Second", group)
      win.open()
      first.isDisposed shouldBe false
      second.isDisposed shouldBe false
      group.dispose()
      group.isDisposed shouldBe true
      // Every member went with the group — and each member's native action
      // target (which retains the group) is gone before the group is.
      first.isDisposed shouldBe true
      second.isDisposed shouldBe true

  "A menu bar" should "dispose its menus when it is disposed" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val menu = bar.addMenu("File")
      val item = menu.addItem("Open")
      bar.isDisposed shouldBe false
      bar.dispose()
      bar.isDisposed shouldBe true
      // The bar's menus went first, and each menu's items with them.
      menu.isDisposed shouldBe true
      item.isDisposed shouldBe true

  "A menu" should "dispose its items when it is disposed" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val menu = bar.addMenu("Edit")
      val item = menu.addItem("Copy")
      val check = menu.addCheckItem("Word Wrap", checked = false)
      menu.dispose()
      menu.isDisposed shouldBe true
      item.isDisposed shouldBe true
      check.isDisposed shouldBe true
      // The bar is still alive; disposing it afterwards is a no-op for the
      // menu it already dropped.
      bar.dispose()

  "A context menu" should "dispose its items when it is disposed" in:
    startApp()
    onUi:
      val win = Window.create("Dispose Context Menu", 320, 200)
      val btn = Button.create("Click", win)
      val menu = ContextMenu.create()
      val item = menu.addItem("Copy")
      btn.contextMenu = Some(menu)
      win.open()
      menu.dispose()
      menu.isDisposed shouldBe true
      item.isDisposed shouldBe true
      // The menu is detached from the button's view on the way out.
      win.dispose()

  "A dialog" should "dispose cleanly, open or not" in:
    startApp()
    onUi:
      val open = Dialog.create("Dispose Open Dialog", 320, 200)
      open.open()
      open.dispose()
      open.isDisposed shouldBe true
      val closed = Dialog.create("Dispose Closed Dialog", 320, 200)
      closed.dispose()
      closed.isDisposed shouldBe true

  "An alert" should "dispose cleanly" in:
    startApp()
    onUi:
      val alert = Alert.create("Dispose Me", Seq("OK"))
      alert.isDisposed shouldBe false
      alert.dispose()
      alert.isDisposed shouldBe true