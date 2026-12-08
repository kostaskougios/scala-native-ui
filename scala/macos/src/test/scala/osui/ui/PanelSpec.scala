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
 * Verifies the JNI-backed panel (the first container) against a real AppKit
 * `NSBox`: creation, the enabled/visibility round-trip, bounds, the children
 * bookkeeping, the empty-label contract, and coexistence with other widgets.
 *
 * A panel fires no events of its own, so there is no event path to exercise;
 * the suite still runs against the OS-neutral `osui.ui` API and is pinned onto
 * one dedicated UI thread because AppKit is not thread-safe. Throwables are
 * rethrown on the test thread so failures are never silently swallowed.
 */
class PanelSpec extends AnyFlatSpec with Matchers:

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

  "Panel" should "create a native panel inside a window" in:
    startApp()
    onUi:
      val win = Window.create("Panel Test", 320, 240)
      val panel = Panel.create(win)
      panel.id should not be 0L
      // A panel is a container like any other.
      panel.children shouldBe empty

  it should "round-trip its enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Panel Enabled Test", 320, 240)
      val panel = Panel.create(win)
      panel.isEnabled shouldBe true
      panel.setEnabled(false)
      panel.isEnabled shouldBe false
      panel.setEnabled(true)
      panel.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Panel Visible Test", 320, 240)
      val panel = Panel.create(win)
      panel.isVisible shouldBe true
      panel.setVisible(false)
      panel.isVisible shouldBe false
      panel.setVisible(true)
      panel.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Panel Bounds Test", 320, 240)
      val panel = Panel.create(win, Rectangle(30, 40, 200, 120))

      val b = panel.bounds
      b.x shouldBe 30
      b.y shouldBe 40
      b.width shouldBe 200
      b.height shouldBe 120

      panel.setBounds(Rectangle(50, 60, 220, 140))
      val moved = panel.bounds
      moved.x shouldBe 50
      moved.y shouldBe 60
      moved.width shouldBe 220
      moved.height shouldBe 140

  it should "track the children added to and removed from it" in:
    startApp()
    onUi:
      val win = Window.create("Panel Children Test", 320, 240)
      val panel = Panel.create(win)
      val button = Button.create("Go", win)
      val label = Label.create("hi", win)

      panel.children shouldBe empty

      panel.add(button)
      panel.add(label)
      panel.children should contain theSameElementsInOrderAs Seq(button, label)

      panel.remove(button)
      panel.children should contain theSameElementsInOrderAs Seq(label)

      panel.remove(label)
      panel.children shouldBe empty

  it should "carry no label of its own" in:
    startApp()
    onUi:
      val win = Window.create("Panel Text Test", 320, 240)
      val panel = Panel.create(win)
      // A panel has no label; writing one is a no-op.
      panel.text shouldBe ""
      panel.text = "ignored"
      panel.text shouldBe ""

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Panel MixedWidgets Test", 320, 360)
      val panel = Panel.create(win, Rectangle(20, 200, 280, 140))
      val button = Button.create("Go", win, Rectangle(20, 160, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 120, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 80, 200, 24))

      panel.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L

      // The panel is a sibling of the other widgets in the window.
      panel.children shouldBe empty