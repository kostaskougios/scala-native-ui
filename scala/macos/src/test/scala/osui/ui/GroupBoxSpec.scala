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
 * Verifies the JNI-backed group box against a real AppKit `NSBox` with a titled
 * border: creation, the title round-trip, the text-is-the-title contract, the
 * enabled/visibility round-trip, bounds, the children bookkeeping, and
 * coexistence with other widgets.
 *
 * A group box fires no events of its own, so there is no event path to
 * exercise; the suite still runs against the OS-neutral `osui.ui` API and is
 * pinned onto one dedicated UI thread because AppKit is not thread-safe.
 * Throwables are rethrown on the test thread so failures are never silently
 * swallowed.
 */
class GroupBoxSpec extends AnyFlatSpec with Matchers:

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

  "GroupBox" should "create a native group box inside a window" in:
    startApp()
    onUi:
      val win = Window.create("Group Box Test", 320, 240)
      val box = GroupBox.create(win, title = "Settings")
      box.id should not be 0L
      // A group box is a container like any other.
      box.children shouldBe empty

  it should "round-trip its title" in:
    startApp()
    onUi:
      val win = Window.create("Group Box Title Test", 320, 240)
      val box = GroupBox.create(win)

      box.title = "Settings"
      box.title shouldBe "Settings"

      box.title = "Preferences"
      box.title shouldBe "Preferences"

  it should "carry its title as its text" in:
    startApp()
    onUi:
      val win = Window.create("Group Box Text Test", 320, 240)
      val box = GroupBox.create(win, title = "Settings")

      // A group box's text *is* its title, so the two always agree.
      box.text shouldBe "Settings"
      box.title shouldBe "Settings"

      // Writing the text moves the title ...
      box.text = "Preferences"
      box.title shouldBe "Preferences"

      // ... and writing the title moves the text.
      box.title = "Advanced"
      box.text shouldBe "Advanced"

  it should "round-trip its enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Group Box Enabled Test", 320, 240)
      val box = GroupBox.create(win)
      box.isEnabled shouldBe true
      box.setEnabled(false)
      box.isEnabled shouldBe false
      box.setEnabled(true)
      box.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Group Box Visible Test", 320, 240)
      val box = GroupBox.create(win)
      box.isVisible shouldBe true
      box.setVisible(false)
      box.isVisible shouldBe false
      box.setVisible(true)
      box.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Group Box Bounds Test", 320, 240)
      val box = GroupBox.create(win, Rectangle(30, 40, 200, 120))

      val b = box.bounds
      b.x shouldBe 30
      b.y shouldBe 40
      b.width shouldBe 200
      b.height shouldBe 120

      box.setBounds(Rectangle(50, 60, 220, 140))
      val moved = box.bounds
      moved.x shouldBe 50
      moved.y shouldBe 60
      moved.width shouldBe 220
      moved.height shouldBe 140

  it should "track the children added to and removed from it" in:
    startApp()
    onUi:
      val win = Window.create("Group Box Children Test", 320, 240)
      val box = GroupBox.create(win)
      val button = Button.create("Go", win)
      val label = Label.create("hi", win)

      box.children shouldBe empty

      box.add(button)
      box.add(label)
      box.children should contain theSameElementsInOrderAs Seq(button, label)

      box.remove(button)
      box.children should contain theSameElementsInOrderAs Seq(label)

      box.remove(label)
      box.children shouldBe empty

  it should "coexist with a panel and a button in one window" in:
    startApp()
    onUi:
      val win = Window.create("Group Box MixedWidgets Test", 320, 360)
      val box = GroupBox.create(win, Rectangle(20, 200, 280, 140), title = "Settings")
      val panel = Panel.create(win, Rectangle(20, 160, 280, 30))
      val button = Button.create("Go", win, Rectangle(20, 120, 140, 40))

      box.id should not be 0L
      panel.id should not be 0L
      button.id should not be 0L

      // The group box and the panel are siblings in the window.
      box.children shouldBe empty
      panel.children shouldBe empty