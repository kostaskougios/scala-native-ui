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
 * Verifies the JNI-backed toolbar against a real AppKit `NSToolbar`: a toolbar
 * attached to a window, its items added / removed / renamed in order, the native
 * item count agreeing with the Scala-side list, the item activation event firing
 * (and stopping) as listeners come and go, the toolbar's own visibility
 * round-trip, and disposal leaving the toolbar inert.
 *
 * The event path is exercised through the simulate helper, which routes the click
 * through the same native callback the real click reaches, so no live mouse or
 * event loop is needed. Written against the OS-neutral `osui.ui` API, and pinned
 * onto one dedicated UI thread because AppKit is not thread-safe; throwables are
 * rethrown on the test thread so failures are never silently swallowed.
 */
class ToolbarSpec extends AnyFlatSpec with Matchers:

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

  /** The number of items the toolbar holds natively. */
  private def nativeItemCount(toolbar: Toolbar): Int =
    Ui.nativeBridge.nToolbarGetItemCount(toolbar.nativeHandle)

  "Toolbar" should "create a native toolbar attached to a window" in:
    startApp()
    onUi:
      val win = Window.create("Toolbar Test", 320, 240)
      val toolbar = Toolbar.create(win)
      toolbar.id should not be 0L
      // A fresh toolbar is empty.
      toolbar.items shouldBe empty
      nativeItemCount(toolbar) shouldBe 0

  it should "add items in the order they were added" in:
    startApp()
    onUi:
      val win = Window.create("Toolbar Add Test", 320, 240)
      val toolbar = Toolbar.create(win)
      val save = toolbar.addItem("Save")
      val open = toolbar.addItem("Open")

      toolbar.items.map(_.title).toList shouldBe List("Save", "Open")
      nativeItemCount(toolbar) shouldBe 2
      // Every item carries its own stable identifier.
      List(save.id, open.id).distinct.size shouldBe 2

  it should "round-trip an item's title" in:
    startApp()
    onUi:
      val win = Window.create("Toolbar Title Test", 320, 240)
      val toolbar = Toolbar.create(win)
      val item = toolbar.addItem("Save")
      item.title shouldBe "Save"
      item.title = "Save…"
      item.title shouldBe "Save…"
      // The rename is visible through the toolbar's item list too.
      toolbar.items.head.title shouldBe "Save…"

  it should "remove an item from the toolbar" in:
    startApp()
    onUi:
      val win = Window.create("Toolbar Remove Test", 320, 240)
      val toolbar = Toolbar.create(win)
      toolbar.addItem("Save")
      val open = toolbar.addItem("Open")
      toolbar.addItem("Quit")

      toolbar.removeItem(open)
      toolbar.items.map(_.title).toList shouldBe List("Save", "Quit")
      nativeItemCount(toolbar) shouldBe 2
      toolbar.items should not contain open

      // Removing the same item twice is a no-op the second time.
      toolbar.removeItem(open)
      toolbar.items.size shouldBe 2
      nativeItemCount(toolbar) shouldBe 2

  it should "fire an action event when an item is activated" in:
    startApp()
    onUi:
      val win = Window.create("Toolbar Action Test", 320, 240)
      val toolbar = Toolbar.create(win)
      val item = toolbar.addItem("Save")

      var fired = 0
      var seenId = -1L
      item.onAction: e =>
        fired += 1
        seenId = e.componentId

      Ui.simulateToolbarItemClick(item)

      fired shouldBe 1
      seenId shouldBe item.id

  it should "stop firing after the action listener is removed" in:
    startApp()
    onUi:
      val win = Window.create("Toolbar OffAction Test", 320, 240)
      val toolbar = Toolbar.create(win)
      val item = toolbar.addItem("Save")

      var fired = 0
      val sub = item.onAction(_ => fired += 1)
      Ui.simulateToolbarItemClick(item)
      fired shouldBe 1

      item.offAction(sub)
      Ui.simulateToolbarItemClick(item)
      fired shouldBe 1

  it should "report and change its own visibility" in:
    startApp()
    onUi:
      val win = Window.create("Toolbar Visible Test", 320, 240)
      val toolbar = Toolbar.create(win)
      toolbar.isVisible shouldBe true
      toolbar.setVisible(false)
      toolbar.isVisible shouldBe false
      toolbar.setVisible(true)
      toolbar.isVisible shouldBe true

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Toolbar MixedWidgets Test", 320, 360)
      val toolbar = Toolbar.create(win)
      val button = Button.create("Go", win, Rectangle(20, 160, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 120, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 80, 200, 24))
      val item = toolbar.addItem("Save")

      toolbar.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L
      item.id should not be 0L

  it should "become inert after disposal" in:
    startApp()
    onUi:
      val win = Window.create("Toolbar Dispose Test", 320, 240)
      val toolbar = Toolbar.create(win)
      val save = toolbar.addItem("Save")
      val open = toolbar.addItem("Open")

      toolbar.dispose()

      toolbar.isDisposed shouldBe true
      save.isDisposed shouldBe true
      open.isDisposed shouldBe true
      // The disposed toolbar is inert: reading it back does not crash and it
      // reports itself hidden.
      toolbar.isVisible shouldBe false