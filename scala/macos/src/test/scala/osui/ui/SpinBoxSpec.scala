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
 * Verifies the JNI-backed spin box against a real AppKit NSStepper: the range,
 * the step, the value (clamped, not ignored, when out of range), the text
 * contract (value as a string / parse back), enabled, visibility, bounds, and
 * the value-change event (fired for a user step, silent for a programmatic
 * write).
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class SpinBoxSpec extends AnyFlatSpec with Matchers:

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

  "SpinBox" should "create a native spin box" in:
    startApp()
    onUi:
      val win = Window.create("Spin Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.id should not be 0L
      spin.isEnabled shouldBe true
      spin.isVisible shouldBe true

  it should "round-trip its range" in:
    startApp()
    onUi:
      val win = Window.create("Spin Range Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.minValue = 0.0
      spin.maxValue = 10.0
      spin.minValue shouldBe 0.0
      spin.maxValue shouldBe 10.0

  it should "set and read back its value" in:
    startApp()
    onUi:
      val win = Window.create("Spin Value Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.minValue = 0.0
      spin.maxValue = 10.0

      spin.value = 5.0
      spin.value shouldBe 5.0

      // An out-of-range write is clamped into the range, not ignored.
      spin.value = 15.0
      spin.value shouldBe 10.0
      spin.value = -3.0
      spin.value shouldBe 0.0

  it should "round-trip its increment" in:
    startApp()
    onUi:
      val win = Window.create("Spin Increment Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.increment = 5.0
      spin.increment shouldBe 5.0
      spin.increment = 0.5
      spin.increment shouldBe 0.5

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Spin Enabled Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.isEnabled shouldBe true
      spin.setEnabled(false)
      spin.isEnabled shouldBe false
      spin.setEnabled(true)
      spin.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Spin Visible Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.isVisible shouldBe true
      spin.setVisible(false)
      spin.isVisible shouldBe false
      spin.setVisible(true)
      spin.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Spin Bounds Test", 320, 240)
      val spin = SpinBox.create(win, Rectangle(10, 20, 24, 28))

      val b = spin.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 24
      b.height shouldBe 28

      spin.setBounds(Rectangle(30, 40, 32, 36))
      val moved = spin.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 32
      moved.height shouldBe 36

  it should "round-trip its value as text" in:
    startApp()
    onUi:
      val win = Window.create("Spin Text Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.minValue = 0.0
      spin.maxValue = 10.0

      spin.value = 5.0
      spin.text shouldBe "5.0"

      // Writing the text moves the value, silently.
      spin.text = "7.5"
      spin.value shouldBe 7.5

      // Text that is not a number is ignored.
      spin.text = "not a number"
      spin.value shouldBe 7.5

  it should "fire a value-change event when the user steps the value" in:
    startApp()
    onUi:
      val win = Window.create("Spin SelEvent Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.minValue = 0.0
      spin.maxValue = 10.0
      spin.value = 2.0

      var fired = 0
      var seenId = -1L
      var seenOld = -1.0
      var seenNew = -1.0
      spin.onValueChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldValue
        seenNew = e.newValue

      Ui.simulateSpinBoxChange(spin, 5.0)

      fired shouldBe 1
      seenId shouldBe spin.id
      seenOld shouldBe 2.0
      seenNew shouldBe 5.0
      spin.value shouldBe 5.0

  it should "chain old and new values across successive steps" in:
    startApp()
    onUi:
      val win = Window.create("Spin Chain Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.minValue = 0.0
      spin.maxValue = 10.0
      spin.value = 2.0

      val seen = new java.util.ArrayList[(Double, Double)]()
      spin.onValueChanged: e =>
        seen.add((e.oldValue, e.newValue))

      Ui.simulateSpinBoxChange(spin, 3.0)
      Ui.simulateSpinBoxChange(spin, 4.0)

      seen.size() shouldBe 2
      seen.get(0) shouldBe ((2.0, 3.0))
      seen.get(1) shouldBe ((3.0, 4.0))

  it should "not fire an event when the value is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Spin Silent Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.minValue = 0.0
      spin.maxValue = 10.0

      val fired = new AtomicInteger(0)
      spin.onValueChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      spin.value = 5.0
      fired.get() shouldBe 0
      spin.value shouldBe 5.0

      // Neither does writing the text.
      spin.text = "6.0"
      fired.get() shouldBe 0
      spin.value shouldBe 6.0

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Spin MultiListener Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.minValue = 0.0
      spin.maxValue = 10.0

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      spin.onValueChanged(_ => first.incrementAndGet())
      spin.onValueChanged(_ => second.incrementAndGet())

      Ui.simulateSpinBoxChange(spin, 5.0)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Spin Off Test", 320, 240)
      val spin = SpinBox.create(win)
      spin.minValue = 0.0
      spin.maxValue = 10.0

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = spin.onValueChanged(_ => kept.incrementAndGet())
      val removedSub = spin.onValueChanged(_ => removed.incrementAndGet())

      spin.offValueChanged(removedSub)

      Ui.simulateSpinBoxChange(spin, 5.0)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      spin.offValueChanged(keptSub)
      Ui.simulateSpinBoxChange(spin, 6.0)

      kept.get() shouldBe 1

  it should "not fire an event for a different spin box" in:
    startApp()
    onUi:
      val win = Window.create("Spin Isolation Test", 320, 320)
      val a = SpinBox.create(win, Rectangle(20, 220, 24, 28))
      val b = SpinBox.create(win, Rectangle(60, 220, 24, 28))

      val hits = new AtomicInteger(0)
      a.onValueChanged(_ => hits.incrementAndGet())

      Ui.simulateSpinBoxChange(b, 5.0)
      hits.get() shouldBe 0

      Ui.simulateSpinBoxChange(a, 5.0)
      hits.get() shouldBe 1

  it should "coexist with a combo box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Spin MixedWidgets Test", 320, 360)
      val spin = SpinBox.create(win, Rectangle(20, 280, 24, 28))
      val combo = ComboBox.create(Seq("Milk", "Water"), win, Rectangle(60, 280, 200, 28))
      val label = Label.create("pick a drink", win, Rectangle(20, 220, 200, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 190, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 130, 140, 40))

      spin.minValue = 0.0
      spin.maxValue = 10.0
      spin.value = 3.0
      combo.onSelectionChanged(e => label.text = s"chose ${combo.items(e.selectedIndex)}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      // The spin box holds its value while the other widgets stay interactive.
      Ui.simulateComboBoxSelect(combo, 1)
      label.text shouldBe "chose Water"
      spin.value shouldBe 3.0