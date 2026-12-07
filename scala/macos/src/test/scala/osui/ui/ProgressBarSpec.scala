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
 * Verifies the JNI-backed progress bar against a real AppKit
 * NSProgressIndicator: the range, the value (clamped, not ignored, when out of
 * range), the determinate/indeterminate switch, the text contract (value as a
 * string / parse back), enabled (remembered intent — the control has no
 * native switch), visibility, and bounds.
 *
 * The bar is display-only and fires no events, so there is no event section
 * here. Written against the OS-neutral `osui.ui` API, and pinned onto one
 * dedicated UI thread because AppKit is not thread-safe; throwables are
 * rethrown on the test thread so failures are never silently swallowed.
 */
class ProgressBarSpec extends AnyFlatSpec with Matchers:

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

  "ProgressBar" should "create a native progress bar" in:
    startApp()
    onUi:
      val win = Window.create("Progress Test", 320, 240)
      val bar = ProgressBar.create(win)
      bar.id should not be 0L
      // A freshly created bar is determinate (the bridge's choice: AppKit's
      // own default is indeterminate).
      bar.isIndeterminate shouldBe false
      bar.isEnabled shouldBe true
      bar.isVisible shouldBe true

  it should "round-trip its range" in:
    startApp()
    onUi:
      val win = Window.create("Progress Range Test", 320, 240)
      val bar = ProgressBar.create(win)
      bar.minValue = 10.0
      bar.maxValue = 50.0
      bar.minValue shouldBe 10.0
      bar.maxValue shouldBe 50.0

  it should "set and read back its value" in:
    startApp()
    onUi:
      val win = Window.create("Progress Value Test", 320, 240)
      val bar = ProgressBar.create(win)
      bar.minValue = 0.0
      bar.maxValue = 100.0

      bar.value = 25.0
      bar.value shouldBe 25.0

      // An out-of-range write is clamped into the range, not ignored.
      bar.value = 150.0
      bar.value shouldBe 100.0
      bar.value = -5.0
      bar.value shouldBe 0.0

  it should "round-trip its indeterminate state" in:
    startApp()
    onUi:
      val win = Window.create("Progress Indeterminate Test", 320, 240)
      val bar = ProgressBar.create(win)
      bar.isIndeterminate shouldBe false
      bar.setIndeterminate(true)
      bar.isIndeterminate shouldBe true
      bar.setIndeterminate(false)
      bar.isIndeterminate shouldBe false

  it should "keep its value across an indeterminate round-trip" in:
    startApp()
    onUi:
      val win = Window.create("Progress ValueKeep Test", 320, 240)
      val bar = ProgressBar.create(win)
      bar.minValue = 0.0
      bar.maxValue = 100.0
      bar.value = 42.0

      bar.setIndeterminate(true)
      bar.isIndeterminate shouldBe true
      bar.value shouldBe 42.0

      bar.setIndeterminate(false)
      bar.value shouldBe 42.0

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Progress Enabled Test", 320, 240)
      val bar = ProgressBar.create(win)
      bar.isEnabled shouldBe true
      bar.setEnabled(false)
      bar.isEnabled shouldBe false
      bar.setEnabled(true)
      bar.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Progress Visible Test", 320, 240)
      val bar = ProgressBar.create(win)
      bar.isVisible shouldBe true
      bar.setVisible(false)
      bar.isVisible shouldBe false
      bar.setVisible(true)
      bar.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Progress Bounds Test", 320, 240)
      val bar = ProgressBar.create(win, Rectangle(10, 20, 220, 20))

      val b = bar.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 220
      b.height shouldBe 20

      bar.setBounds(Rectangle(30, 40, 240, 28))
      val moved = bar.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 240
      moved.height shouldBe 28

  it should "round-trip its value as text" in:
    startApp()
    onUi:
      val win = Window.create("Progress Text Test", 320, 240)
      val bar = ProgressBar.create(win)
      bar.minValue = 0.0
      bar.maxValue = 100.0

      bar.value = 25.0
      bar.text shouldBe "25.0"

      // Writing the text moves the bar.
      bar.text = "75.5"
      bar.value shouldBe 75.5

      // Text that is not a number is ignored.
      bar.text = "not a number"
      bar.value shouldBe 75.5

  it should "coexist with a combo box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Progress MixedWidgets Test", 320, 360)
      val bar = ProgressBar.create(win, Rectangle(20, 280, 200, 20))
      val combo = ComboBox.create(Seq("Milk", "Water"), win, Rectangle(20, 220, 200, 28))
      val label = Label.create("pick a drink", win, Rectangle(20, 190, 200, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 160, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 100, 140, 40))

      bar.minValue = 0.0
      bar.maxValue = 100.0
      bar.value = 60.0
      bar.setIndeterminate(false)

      combo.onSelectionChanged(e => label.text = s"chose ${combo.items(e.selectedIndex)}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      // The bar holds its value while the other widgets stay interactive.
      Ui.simulateComboBoxSelect(combo, 1)
      label.text shouldBe "chose Water"
      bar.value shouldBe 60.0