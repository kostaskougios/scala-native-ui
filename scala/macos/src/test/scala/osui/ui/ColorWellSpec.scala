package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle
import osui.common.Rgb

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed colour well against a real AppKit NSColorWell: the
 * colour (sRGB components, which round-trip exactly), the text contract (colour
 * as a hex string / parse back), enabled, visibility, bounds, and the
 * colour-change event (fired for a user change, silent for a programmatic
 * write).
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class ColorWellSpec extends AnyFlatSpec with Matchers:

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

  // Two sRGB colours whose components round-trip through NSDatePicker's colour
  // space exactly (verified with a standalone probe), so the assertions are
  // deterministic.
  private val Teal   = Rgb(0.25, 0.5, 0.75, 1.0)
  private val Amber  = Rgb(0.2, 0.4, 0.6, 1.0)

  // An 8-bit-representable colour, so its hex form round-trips exactly.
  private val HexColor = Rgb(63 / 255.0, 102 / 255.0, 153 / 255.0, 1.0)

  "ColorWell" should "create a native colour well" in:
    startApp()
    onUi:
      val win = Window.create("Color Test", 320, 240)
      val well = ColorWell.create(win)
      well.id should not be 0L
      well.isEnabled shouldBe true
      well.isVisible shouldBe true

  it should "set and read back its colour" in:
    startApp()
    onUi:
      val win = Window.create("Color Value Test", 320, 240)
      val well = ColorWell.create(win)

      well.color = Teal
      well.color shouldBe Teal

      // Another colour round-trips too.
      well.color = Amber
      well.color shouldBe Amber

  it should "round-trip its colour as text" in:
    startApp()
    onUi:
      val win = Window.create("Color Text Test", 320, 240)
      val well = ColorWell.create(win)

      well.color = HexColor
      well.text shouldBe "#3F6699FF"

      // Writing the hex moves the colour, silently.
      well.text = "#FFCC0080"
      well.color shouldBe Rgb(1.0, 204 / 255.0, 0.0, 128 / 255.0)

      // Text that is not a colour is ignored.
      well.text = "not a colour"
      well.color shouldBe Rgb(1.0, 204 / 255.0, 0.0, 128 / 255.0)

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Color Enabled Test", 320, 240)
      val well = ColorWell.create(win)
      well.isEnabled shouldBe true
      well.setEnabled(false)
      well.isEnabled shouldBe false
      well.setEnabled(true)
      well.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Color Visible Test", 320, 240)
      val well = ColorWell.create(win)
      well.isVisible shouldBe true
      well.setVisible(false)
      well.isVisible shouldBe false
      well.setVisible(true)
      well.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Color Bounds Test", 320, 240)
      val well = ColorWell.create(win, Rectangle(10, 20, 40, 24))

      val b = well.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 40
      b.height shouldBe 24

      well.setBounds(Rectangle(30, 40, 48, 32))
      val moved = well.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 48
      moved.height shouldBe 32

  it should "fire a colour-change event when the user changes the colour" in:
    startApp()
    onUi:
      val win = Window.create("Color SelEvent Test", 320, 240)
      val well = ColorWell.create(win)
      well.color = Teal

      var fired = 0
      var seenId = -1L
      var seenOld = Rgb(0, 0, 0)
      var seenNew = Rgb(0, 0, 0)
      well.onColorChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldColor
        seenNew = e.newColor

      Ui.simulateColorWellChange(well, Amber)

      fired shouldBe 1
      seenId shouldBe well.id
      seenOld shouldBe Teal
      seenNew shouldBe Amber
      well.color shouldBe Amber

  it should "chain old and new colours across successive changes" in:
    startApp()
    onUi:
      val win = Window.create("Color Chain Test", 320, 240)
      val well = ColorWell.create(win)
      well.color = Teal

      val seen = new java.util.ArrayList[(Rgb, Rgb)]()
      well.onColorChanged: e =>
        seen.add((e.oldColor, e.newColor))

      Ui.simulateColorWellChange(well, Amber)
      Ui.simulateColorWellChange(well, Teal)

      seen.size() shouldBe 2
      seen.get(0) shouldBe ((Teal, Amber))
      seen.get(1) shouldBe ((Amber, Teal))

  it should "not fire an event when the colour is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Color Silent Test", 320, 240)
      val well = ColorWell.create(win)

      val fired = new AtomicInteger(0)
      well.onColorChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      well.color = Teal
      fired.get() shouldBe 0
      well.color shouldBe Teal

      // Neither does writing the hex.
      well.text = "#3F6699FF"
      fired.get() shouldBe 0
      well.color shouldBe HexColor

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Color MultiListener Test", 320, 240)
      val well = ColorWell.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      well.onColorChanged(_ => first.incrementAndGet())
      well.onColorChanged(_ => second.incrementAndGet())

      Ui.simulateColorWellChange(well, Amber)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Color Off Test", 320, 240)
      val well = ColorWell.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = well.onColorChanged(_ => kept.incrementAndGet())
      val removedSub = well.onColorChanged(_ => removed.incrementAndGet())

      well.offColorChanged(removedSub)

      Ui.simulateColorWellChange(well, Amber)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      well.offColorChanged(keptSub)
      Ui.simulateColorWellChange(well, Teal)

      kept.get() shouldBe 1

  it should "not fire an event for a different colour well" in:
    startApp()
    onUi:
      val win = Window.create("Color Isolation Test", 320, 320)
      val a = ColorWell.create(win, Rectangle(20, 240, 40, 24))
      val b = ColorWell.create(win, Rectangle(80, 240, 40, 24))

      val hits = new AtomicInteger(0)
      a.onColorChanged(_ => hits.incrementAndGet())

      Ui.simulateColorWellChange(b, Amber)
      hits.get() shouldBe 0

      Ui.simulateColorWellChange(a, Amber)
      hits.get() shouldBe 1

  it should "coexist with a combo box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Color MixedWidgets Test", 320, 360)
      val well = ColorWell.create(win, Rectangle(20, 280, 40, 24))
      val combo = ComboBox.create(Seq("Milk", "Water"), win, Rectangle(80, 280, 200, 28))
      val label = Label.create("pick a drink", win, Rectangle(20, 220, 200, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 190, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 130, 140, 40))

      well.color = Teal
      combo.onSelectionChanged(e => label.text = s"chose ${combo.items(e.selectedIndex)}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      // The well holds its colour while the other widgets stay interactive.
      Ui.simulateComboBoxSelect(combo, 1)
      label.text shouldBe "chose Water"
      well.color shouldBe Teal