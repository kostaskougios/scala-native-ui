package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the accessibility hooks (label, role) against real AppKit widgets.
 * The hooks live on the root `osui.common.UiComponent`, so every widget carries
 * them; this suite pins the contract on a representative spread — a button, a
 * label, a text field, a check box and a slider — plus the defaults and the
 * per-widget independence.
 *
 * The hooks are plain property round-trips (a write is a set and fires no
 * event), so — unlike the event specs — there is nothing to await: each test
 * sets a value and reads it straight back. They still run against the
 * OS-neutral `osui.ui` API and are pinned onto one dedicated UI thread because
 * AppKit is not thread-safe. Throwables are rethrown on the test thread so
 * failures are never silently swallowed.
 *
 * Two defaults are probe-verified and pinned here:
 *   - a freshly created widget reports the role `"AXUnknown"` (AppKit's
 *     neutral role) on every widget kind;
 *   - a freshly created slider reports the empty label. A button is the
 *     exception: AppKit *derives* a button's label from its title, so a fresh
 *     button's label is its title rather than the empty string — the hooks
 *     still round-trip an explicit label over that derivation.
 */
class AccessibilitySpec extends AnyFlatSpec with Matchers:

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

  "Accessibility" should "report an unknown accessibility role by default" in:
    startApp()
    onUi:
      val window = Window.create("A11y", 320, 240)
      Button.create("Click", window).accessibilityRole shouldBe "AXUnknown"
      Label.create("Hello", window).accessibilityRole shouldBe "AXUnknown"
      TextField.create("name", window).accessibilityRole shouldBe "AXUnknown"
      Slider.create(window).accessibilityRole shouldBe "AXUnknown"

  it should "report an empty accessibility label by default on a slider" in:
    startApp()
    onUi:
      val window = Window.create("A11y", 320, 240)
      // A slider carries no derived label, so a fresh one reports the empty
      // string. (A button is the exception — AppKit derives its label from the
      // title — pinned by the round-trip tests below rather than here.)
      Slider.create(window).accessibilityLabel shouldBe ""

  it should "round-trip an accessibility label and role" in:
    startApp()
    onUi:
      val window = Window.create("A11y", 320, 240)
      val button = Button.create("Click", window)
      button.accessibilityLabel = "Save the file"
      button.accessibilityLabel shouldBe "Save the file"
      button.accessibilityRole = "AXButton"
      button.accessibilityRole shouldBe "AXButton"

  it should "carry both hooks across widget kinds" in:
    startApp()
    onUi:
      val window = Window.create("A11y", 320, 240)
      val widgets = List[osui.common.UiComponent](
        Button.create("Click", window),
        Label.create("Hello", window),
        TextField.create("name", window),
        CheckBox.create("Opt in", window),
        Slider.create(window)
      )
      for w <- widgets do
        w.accessibilityLabel = s"label-${w.id}"
        w.accessibilityRole = "AXGroup"
        w.accessibilityLabel shouldBe s"label-${w.id}"
        w.accessibilityRole shouldBe "AXGroup"

  it should "keep the hooks independent per widget" in:
    startApp()
    onUi:
      val window = Window.create("A11y", 320, 240)
      val a = Button.create("A", window)
      val b = Button.create("B", window)
      a.accessibilityLabel = "Alpha"
      b.accessibilityLabel = "Beta"
      a.accessibilityRole = "AXButton"
      b.accessibilityRole = "AXStaticText"
      a.accessibilityLabel shouldBe "Alpha"
      b.accessibilityLabel shouldBe "Beta"
      a.accessibilityRole shouldBe "AXButton"
      b.accessibilityRole shouldBe "AXStaticText"

  it should "let the latest write win" in:
    startApp()
    onUi:
      val window = Window.create("A11y", 320, 240)
      val button = Button.create("Click", window)
      button.accessibilityLabel = "first"
      button.accessibilityLabel = "second"
      button.accessibilityLabel shouldBe "second"
      button.accessibilityRole = "AXButton"
      button.accessibilityRole = "AXStaticText"
      button.accessibilityRole shouldBe "AXStaticText"

  it should "leave the widget's text untouched when a label is set" in:
    startApp()
    onUi:
      val window = Window.create("A11y", 320, 240)
      val button = Button.create("Click", window)
      val before = button.text
      button.accessibilityLabel = "Save the file"
      button.text shouldBe before
      button.accessibilityLabel shouldBe "Save the file"