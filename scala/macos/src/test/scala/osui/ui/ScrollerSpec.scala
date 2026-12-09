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
 * Verifies the JNI-backed scrollable content container against a real AppKit
 * view: creation, the enabled/visibility round-trip, bounds, the content
 * bookkeeping (a scroller holds at most one piece of content — adding a second
 * replaces the one already there, re-adding the same one keeps a single copy,
 * and removing a stranger changes nothing), the layout contract (the content
 * keeps its own size, which is the size of the scrollable area), and the
 * no-label contract.
 *
 * A scroller fires no events of its own, so there is no event path to
 * exercise; the suite still runs against the OS-neutral `osui.ui` API and is
 * pinned onto one dedicated UI thread because AppKit is not thread-safe.
 * Throwables are rethrown on the test thread so failures are never silently
 * swallowed.
 */
class ScrollerSpec extends AnyFlatSpec with Matchers:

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

  "Scroller" should "create a native scroller inside a window" in:
    startApp()
    onUi:
      val win = Window.create("Scroller Test", 320, 240)
      val scroller = Scroller.create(win)
      scroller.id should not be 0L
      // A fresh scroller is an empty container.
      scroller.children shouldBe empty
      scroller.content shouldBe None

  it should "round-trip its enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Scroller Enabled Test", 320, 240)
      val scroller = Scroller.create(win)
      scroller.isEnabled shouldBe true
      scroller.setEnabled(false)
      scroller.isEnabled shouldBe false
      scroller.setEnabled(true)
      scroller.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Scroller Visible Test", 320, 240)
      val scroller = Scroller.create(win)
      scroller.isVisible shouldBe true
      scroller.setVisible(false)
      scroller.isVisible shouldBe false
      scroller.setVisible(true)
      scroller.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Scroller Bounds Test", 320, 240)
      val scroller = Scroller.create(win, Rectangle(30, 40, 200, 120))

      val b = scroller.bounds
      b.x shouldBe 30
      b.y shouldBe 40
      b.width shouldBe 200
      b.height shouldBe 120

      scroller.setBounds(Rectangle(50, 60, 220, 140))
      val moved = scroller.bounds
      moved.x shouldBe 50
      moved.y shouldBe 60
      moved.width shouldBe 220
      moved.height shouldBe 140

  it should "track the content added to and removed from it" in:
    startApp()
    onUi:
      val win = Window.create("Scroller Children Test", 320, 240)
      val scroller = Scroller.create(win)
      val content = Panel.create(win, Rectangle(0, 0, 200, 400))

      scroller.children shouldBe empty

      scroller.add(content)
      scroller.children should contain theSameElementsInOrderAs Seq(content)
      scroller.content shouldBe Some(content)

      scroller.remove(content)
      scroller.children shouldBe empty
      scroller.content shouldBe None

  it should "replace the content it already holds" in:
    startApp()
    onUi:
      val win = Window.create("Scroller Replace Test", 320, 240)
      val scroller = Scroller.create(win)
      val a = Panel.create(win, Rectangle(0, 0, 200, 400))
      val b = Panel.create(win, Rectangle(0, 0, 200, 400))

      scroller.add(a)
      scroller.children should contain theSameElementsInOrderAs Seq(a)

      // A scroller holds at most one piece of content: adding `b` drops `a`.
      scroller.add(b)
      scroller.children should contain theSameElementsInOrderAs Seq(b)
      scroller.content shouldBe Some(b)

  it should "keep a single content when the same one is added twice" in:
    startApp()
    onUi:
      val win = Window.create("Scroller Readd Test", 320, 240)
      val scroller = Scroller.create(win)
      val content = Panel.create(win, Rectangle(0, 0, 200, 400))

      scroller.add(content)
      scroller.add(content)
      scroller.children should contain theSameElementsInOrderAs Seq(content)
      scroller.content shouldBe Some(content)

  it should "ignore removing a component that is not the content" in:
    startApp()
    onUi:
      val win = Window.create("Scroller Stranger Test", 320, 240)
      val scroller = Scroller.create(win)
      val content = Panel.create(win, Rectangle(0, 0, 200, 400))
      val stranger = Panel.create(win, Rectangle(0, 0, 100, 100))

      scroller.add(content)
      scroller.remove(stranger)
      scroller.children should contain theSameElementsInOrderAs Seq(content)
      scroller.content shouldBe Some(content)

  it should "leave the content's own size alone" in:
    startApp()
    onUi:
      val win = Window.create("Scroller ContentSize Test", 320, 240)
      // The default scroller is 220x160 (Scroller.DefaultBounds); the content
      // is twice as tall as the visible area, so it overflows and the scroller
      // can scroll it. The content keeps its own size either way — that size is
      // the size of the scrollable area.
      val scroller = Scroller.create(win)
      val content = Panel.create(win, Rectangle(0, 0, 400, 300))

      scroller.add(content)
      content.bounds.width shouldBe 400
      content.bounds.height shouldBe 300

  it should "carry no label of its own" in:
    startApp()
    onUi:
      val win = Window.create("Scroller Text Test", 320, 240)
      val scroller = Scroller.create(win)
      // A scroller has no label; writing one is a no-op.
      scroller.text shouldBe ""
      scroller.text = "ignored"
      scroller.text shouldBe ""

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Scroller MixedWidgets Test", 320, 360)
      val scroller = Scroller.create(win, Rectangle(20, 200, 280, 140))
      val button = Button.create("Go", win, Rectangle(20, 160, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 120, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 80, 200, 24))

      scroller.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L

      // The scroller is a sibling of the other widgets in the window.
      scroller.children shouldBe empty