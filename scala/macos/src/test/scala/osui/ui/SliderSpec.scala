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
 * Verifies the JNI-backed slider against a real AppKit NSSlider: the range,
 * the value (clamped, not ignored, when out of range), orientation, tick
 * marks, the text contract (value as a string / parse back), enabled,
 * visibility, bounds, and the value-change event (fired for a user move,
 * silent for a programmatic write).
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class SliderSpec extends AnyFlatSpec with Matchers:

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

  "Slider" should "create a native slider" in:
    startApp()
    onUi:
      val win = Window.create("Slider Test", 320, 240)
      val slider = Slider.create(win)
      slider.id should not be 0L
      slider.isEnabled shouldBe true
      slider.isVisible shouldBe true

  it should "round-trip its range" in:
    startApp()
    onUi:
      val win = Window.create("Slider Range Test", 320, 240)
      val slider = Slider.create(win)
      slider.minValue = 10.0
      slider.maxValue = 50.0
      slider.minValue shouldBe 10.0
      slider.maxValue shouldBe 50.0

  it should "set and read back its value" in:
    startApp()
    onUi:
      val win = Window.create("Slider Value Test", 320, 240)
      val slider = Slider.create(win)
      slider.minValue = 0.0
      slider.maxValue = 100.0

      slider.value = 25.0
      slider.value shouldBe 25.0

      // An out-of-range write is clamped into the range, not ignored.
      slider.value = 150.0
      slider.value shouldBe 100.0
      slider.value = -5.0
      slider.value shouldBe 0.0

  it should "toggle its vertical state" in:
    startApp()
    onUi:
      val win = Window.create("Slider Vertical Test", 320, 240)
      val slider = Slider.create(win)
      slider.isVertical shouldBe false
      slider.setVertical(true)
      slider.isVertical shouldBe true
      slider.setVertical(false)
      slider.isVertical shouldBe false

  it should "set and read back its tick marks" in:
    startApp()
    onUi:
      val win = Window.create("Slider Ticks Test", 320, 240)
      val slider = Slider.create(win)
      slider.numberOfTickMarks shouldBe 0
      slider.setNumberOfTickMarks(5)
      slider.numberOfTickMarks shouldBe 5
      slider.setNumberOfTickMarks(0)
      slider.numberOfTickMarks shouldBe 0

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Slider Enabled Test", 320, 240)
      val slider = Slider.create(win)
      slider.isEnabled shouldBe true
      slider.setEnabled(false)
      slider.isEnabled shouldBe false
      slider.setEnabled(true)
      slider.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Slider Visible Test", 320, 240)
      val slider = Slider.create(win)
      slider.isVisible shouldBe true
      slider.setVisible(false)
      slider.isVisible shouldBe false
      slider.setVisible(true)
      slider.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Slider Bounds Test", 320, 240)
      val slider = Slider.create(win, Rectangle(10, 20, 220, 24))

      val b = slider.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 220
      b.height shouldBe 24

      slider.setBounds(Rectangle(30, 40, 240, 32))
      val moved = slider.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 240
      moved.height shouldBe 32

  it should "round-trip its value as text" in:
    startApp()
    onUi:
      val win = Window.create("Slider Text Test", 320, 240)
      val slider = Slider.create(win)
      slider.minValue = 0.0
      slider.maxValue = 100.0

      slider.value = 25.0
      slider.text shouldBe "25.0"

      // Writing the text moves the knob, silently.
      slider.text = "75.5"
      slider.value shouldBe 75.5

      // Text that is not a number is ignored.
      slider.text = "not a number"
      slider.value shouldBe 75.5

  it should "fire a value-change event when the user moves the slider" in:
    startApp()
    onUi:
      val win = Window.create("Slider SelEvent Test", 320, 240)
      val slider = Slider.create(win)
      slider.minValue = 0.0
      slider.maxValue = 100.0
      slider.value = 10.0

      var fired = 0
      var seenId = -1L
      var seenOld = -1.0
      var seenNew = -1.0
      slider.onValueChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldValue
        seenNew = e.newValue

      Ui.simulateSliderChange(slider, 25.0)

      fired shouldBe 1
      seenId shouldBe slider.id
      seenOld shouldBe 10.0
      seenNew shouldBe 25.0
      slider.value shouldBe 25.0

  it should "chain old and new values across successive changes" in:
    startApp()
    onUi:
      val win = Window.create("Slider Chain Test", 320, 240)
      val slider = Slider.create(win)
      slider.minValue = 0.0
      slider.maxValue = 100.0
      slider.value = 10.0

      val seen = new java.util.ArrayList[(Double, Double)]()
      slider.onValueChanged: e =>
        seen.add((e.oldValue, e.newValue))

      Ui.simulateSliderChange(slider, 30.0)
      Ui.simulateSliderChange(slider, 60.0)

      seen.size() shouldBe 2
      seen.get(0) shouldBe ((10.0, 30.0))
      seen.get(1) shouldBe ((30.0, 60.0))

  it should "not fire an event when the value is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Slider Silent Test", 320, 240)
      val slider = Slider.create(win)
      slider.minValue = 0.0
      slider.maxValue = 100.0

      val fired = new AtomicInteger(0)
      slider.onValueChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      slider.value = 50.0
      fired.get() shouldBe 0
      slider.value shouldBe 50.0

      // Neither does writing the text.
      slider.text = "60.0"
      fired.get() shouldBe 0
      slider.value shouldBe 60.0

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Slider MultiListener Test", 320, 240)
      val slider = Slider.create(win)
      slider.minValue = 0.0
      slider.maxValue = 100.0

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      slider.onValueChanged(_ => first.incrementAndGet())
      slider.onValueChanged(_ => second.incrementAndGet())

      Ui.simulateSliderChange(slider, 25.0)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Slider Off Test", 320, 240)
      val slider = Slider.create(win)
      slider.minValue = 0.0
      slider.maxValue = 100.0

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = slider.onValueChanged(_ => kept.incrementAndGet())
      val removedSub = slider.onValueChanged(_ => removed.incrementAndGet())

      slider.offValueChanged(removedSub)

      Ui.simulateSliderChange(slider, 25.0)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      slider.offValueChanged(keptSub)
      Ui.simulateSliderChange(slider, 50.0)

      kept.get() shouldBe 1

  it should "not fire an event for a different slider" in:
    startApp()
    onUi:
      val win = Window.create("Slider Isolation Test", 320, 320)
      val a = Slider.create(win, Rectangle(20, 220, 200, 24))
      val b = Slider.create(win, Rectangle(20, 160, 200, 24))

      val hits = new AtomicInteger(0)
      a.onValueChanged(_ => hits.incrementAndGet())

      Ui.simulateSliderChange(b, 25.0)
      hits.get() shouldBe 0

      Ui.simulateSliderChange(a, 25.0)
      hits.get() shouldBe 1

  it should "coexist with a combo box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Slider MixedWidgets Test", 320, 360)
      val slider = Slider.create(win, Rectangle(20, 280, 200, 24))
      val combo = ComboBox.create(Seq("Milk", "Water"), win, Rectangle(20, 220, 200, 28))
      val label = Label.create("volume: 0", win, Rectangle(20, 190, 200, 24))
      val box = CheckBox.create("mute", win, Rectangle(20, 160, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 100, 140, 40))

      slider.minValue = 0.0
      slider.maxValue = 100.0
      slider.onValueChanged: e =>
        label.text = s"volume: ${e.newValue.toInt}"
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateSliderChange(slider, 42.0)
      label.text shouldBe "volume: 42"
      slider.value shouldBe 42.0
      combo.selectedIndex shouldBe -1