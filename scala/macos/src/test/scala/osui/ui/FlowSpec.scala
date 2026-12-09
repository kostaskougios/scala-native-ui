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
 * Verifies the JNI-backed flow layout container against a real AppKit view:
 * creation, the enabled/visibility round-trip, bounds, the spacing round-trip,
 * the children bookkeeping, and the layout contract (children are placed in
 * rows, a child that no longer fits the container's width wraps onto a new row,
 * and the layout is re-run when the container is resized or its spacing changes).
 *
 * A flow fires no events of its own, so there is no event path to exercise;
 * the suite still runs against the OS-neutral `osui.ui` API and is pinned onto
 * one dedicated UI thread because AppKit is not thread-safe. Throwables are
 * rethrown on the test thread so failures are never silently swallowed.
 */
class FlowSpec extends AnyFlatSpec with Matchers:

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

  "Flow" should "create a native flow inside a window" in:
    startApp()
    onUi:
      val win = Window.create("Flow Test", 320, 240)
      val flow = Flow.create(win)
      flow.id should not be 0L
      // A fresh flow is an empty container.
      flow.children shouldBe empty

  it should "round-trip its enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Flow Enabled Test", 320, 240)
      val flow = Flow.create(win)
      flow.isEnabled shouldBe true
      flow.setEnabled(false)
      flow.isEnabled shouldBe false
      flow.setEnabled(true)
      flow.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Flow Visible Test", 320, 240)
      val flow = Flow.create(win)
      flow.isVisible shouldBe true
      flow.setVisible(false)
      flow.isVisible shouldBe false
      flow.setVisible(true)
      flow.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Flow Bounds Test", 320, 240)
      val flow = Flow.create(win, Rectangle(30, 40, 200, 120))

      val b = flow.bounds
      b.x shouldBe 30
      b.y shouldBe 40
      b.width shouldBe 200
      b.height shouldBe 120

      flow.setBounds(Rectangle(50, 60, 220, 140))
      val moved = flow.bounds
      moved.x shouldBe 50
      moved.y shouldBe 60
      moved.width shouldBe 220
      moved.height shouldBe 140

  it should "round-trip its spacing" in:
    startApp()
    onUi:
      val win = Window.create("Flow Spacing Test", 320, 240)
      val flow = Flow.create(win)
      flow.spacing shouldBe 0
      flow.spacing = 12
      flow.spacing shouldBe 12
      flow.spacing = 0
      flow.spacing shouldBe 0

  it should "track the children added to and removed from it" in:
    startApp()
    onUi:
      val win = Window.create("Flow Children Test", 320, 240)
      val flow = Flow.create(win)
      val a = Button.create("A", win)
      val b = Label.create("hi", win)

      flow.children shouldBe empty

      flow.add(a)
      flow.add(b)
      flow.children should contain theSameElementsInOrderAs Seq(a, b)

      flow.remove(a)
      flow.children should contain theSameElementsInOrderAs Seq(b)

      flow.remove(b)
      flow.children shouldBe empty

  it should "lay its children out in rows and wrap at its width" in:
    startApp()
    onUi:
      val win = Window.create("Flow Wrap Test", 480, 320)
      // A 300-wide flow with a 10-point gap; four 90x40 children. Three fit on
      // the first row (3*90 + 2*10 = 290 <= 300); the fourth (290 + 10 + 90 =
      // 390 > 300) wraps onto a second row beneath it.
      val flow = Flow.create(win, Rectangle(20, 20, 300, 200))
      flow.spacing = 10
      val kids = (1 to 4).map(i => Button.create(s"B$i", flow, Rectangle(0, 0, 90, 40)))
      kids.foreach(flow.add)

      // First row: top-aligned at y = 200 - 40 = 160, spaced 100 apart.
      kids(0).bounds shouldBe Rectangle(0, 160, 90, 40)
      kids(1).bounds shouldBe Rectangle(100, 160, 90, 40)
      kids(2).bounds shouldBe Rectangle(200, 160, 90, 40)
      // Second row: the wrap drops the row top by (40 + 10), so y = 110.
      kids(3).bounds shouldBe Rectangle(0, 110, 90, 40)

  it should "re-lay out its children when its bounds change" in:
    startApp()
    onUi:
      val win = Window.create("Flow Resize Test", 480, 320)
      // A 300-wide flow only fits three 90x40 children per row.
      val flow = Flow.create(win, Rectangle(20, 20, 300, 200))
      flow.spacing = 10
      val kids = (1 to 4).map(i => Button.create(s"B$i", flow, Rectangle(0, 0, 90, 40)))
      kids.foreach(flow.add)
      kids(3).bounds.y shouldBe 110   // wrapped onto the second row

      // Widening the flow to 400 lets all four fit on the first row again.
      flow.setBounds(Rectangle(20, 20, 400, 200))
      kids(0).bounds shouldBe Rectangle(0, 160, 90, 40)
      kids(1).bounds shouldBe Rectangle(100, 160, 90, 40)
      kids(2).bounds shouldBe Rectangle(200, 160, 90, 40)
      kids(3).bounds shouldBe Rectangle(300, 160, 90, 40)

  it should "re-lay out its children when its spacing changes" in:
    startApp()
    onUi:
      val win = Window.create("Flow SpacingChange Test", 480, 320)
      // A 300-wide flow with no gap fits three 90x40 children per row.
      val flow = Flow.create(win, Rectangle(20, 20, 300, 200))
      val kids = (1 to 4).map(i => Button.create(s"B$i", flow, Rectangle(0, 0, 90, 40)))
      kids.foreach(flow.add)
      // With spacing 0 the wrapped child sits directly beneath the first row.
      kids(3).bounds shouldBe Rectangle(0, 120, 90, 40)

      // A 10-point gap pushes the second row down by 10.
      flow.spacing = 10
      kids(3).bounds shouldBe Rectangle(0, 110, 90, 40)

  it should "carry no label of its own" in:
    startApp()
    onUi:
      val win = Window.create("Flow Text Test", 320, 240)
      val flow = Flow.create(win)
      // A flow has no label; writing one is a no-op.
      flow.text shouldBe ""
      flow.text = "ignored"
      flow.text shouldBe ""

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Flow MixedWidgets Test", 320, 360)
      val flow = Flow.create(win, Rectangle(20, 200, 280, 140))
      val button = Button.create("Go", win, Rectangle(20, 160, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 120, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 80, 200, 24))

      flow.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L

      // The flow is a sibling of the other widgets in the window.
      flow.children shouldBe empty