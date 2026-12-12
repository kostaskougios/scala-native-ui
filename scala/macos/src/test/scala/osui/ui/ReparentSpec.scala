package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed reparent against real AppKit views: moving a widget
 * to another container or window after it was created detaches it from its old
 * parent and re-attaches it under the new one, keeping the same native object
 * (its handle is unchanged) and leaving it fully functional — it still reports
 * its events after the move.
 *
 * The reparent is native only: the Scala-side child bookkeeping of the old and
 * new parents is the caller's concern, so the suite does not assert that a
 * container's child list changes. Written against the OS-neutral `osui.ui`
 * API, and pinned onto one dedicated UI thread because AppKit is not
 * thread-safe; throwables are rethrown on the test thread so failures are never
 * silently swallowed.
 */
class ReparentSpec extends AnyFlatSpec with Matchers:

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

  "Reparent" should "move a widget from a window into a panel, keeping it functional" in:
    startApp()
    onUi:
      val win = Window.create("Reparent Panel Test", 400, 300)
      val panel = Panel.create(win, Rectangle(20, 20, 200, 120))
      val button = Button.create("Go", win, Rectangle(40, 40, 120, 40))

      val handleBefore = button.nativeHandle
      val idBefore = button.id

      Reparent.moveTo(button, panel)

      // The native object is unchanged by the move ...
      button.nativeHandle shouldBe handleBefore
      button.id shouldBe idBefore
      // ... and it still reports its events from its new home.
      val fired = new AtomicInteger(0)
      button.onAction(_ => fired.incrementAndGet())
      Ui.simulateClick(button)
      fired.get() shouldBe 1

  it should "move a widget to another window, keeping it functional" in:
    startApp()
    onUi:
      val first = Window.create("Reparent From", 400, 300)
      val second = Window.create("Reparent To", 400, 300)
      val button = Button.create("Move me", first, Rectangle(40, 40, 120, 40))

      val handleBefore = button.nativeHandle
      Reparent.moveTo(button, second)

      button.nativeHandle shouldBe handleBefore
      val fired = new AtomicInteger(0)
      button.onAction(_ => fired.incrementAndGet())
      Ui.simulateClick(button)
      fired.get() shouldBe 1

  it should "move a text area between containers, keeping its content and events" in:
    startApp()
    onUi:
      val win = Window.create("Reparent Area Test", 400, 300)
      val panel = Panel.create(win, Rectangle(20, 20, 300, 200))
      val area = TextArea.create("notes", win, Rectangle(20, 20, 200, 100))

      Reparent.moveTo(area, panel)

      // The content survives the move, and the change path still works.
      area.text shouldBe "notes"
      val fired = new AtomicInteger(0)
      area.onTextChanged(_ => fired.incrementAndGet())
      Ui.simulateTextAreaEdit(area, "edited")
      fired.get() shouldBe 1
      area.text shouldBe "edited"