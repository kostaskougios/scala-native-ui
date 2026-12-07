package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Font
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed font chooser against a real AppKit font panel: the
 * font (family + point size, which round-trip exactly), the text contract
 * (font as "<family> <size>" / parse back), enabled, visibility, bounds, and
 * the font-change event (fired for a user change, silent for a programmatic
 * write).
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class FontChooserSpec extends AnyFlatSpec with Matchers:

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

  // Two families whose family + size survive the font manager's conversion
  // exactly (verified with a standalone probe), so the assertions are
  // deterministic.
  private val Helvetica12 = Font("Helvetica", 12.0)
  private val Arial14     = Font("Arial", 14.0)

  "FontChooser" should "create a native font chooser" in:
    startApp()
    onUi:
      val win = Window.create("Font Test", 320, 240)
      val chooser = FontChooser.create(win)
      chooser.id should not be 0L
      chooser.isEnabled shouldBe true
      chooser.isVisible shouldBe true

  it should "set and read back its font" in:
    startApp()
    onUi:
      val win = Window.create("Font Value Test", 320, 240)
      val chooser = FontChooser.create(win)

      chooser.font = Helvetica12
      chooser.font shouldBe Helvetica12

      // Another font round-trips too.
      chooser.font = Arial14
      chooser.font shouldBe Arial14

  it should "round-trip its font as text" in:
    startApp()
    onUi:
      val win = Window.create("Font Text Test", 320, 240)
      val chooser = FontChooser.create(win)

      chooser.font = Helvetica12
      chooser.text shouldBe "Helvetica 12.0"

      // Writing the text moves the font, silently.
      chooser.text = "Arial 14.0"
      chooser.font shouldBe Arial14

      // Text that is not a font is ignored.
      chooser.text = "not a font"
      chooser.font shouldBe Arial14

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Font Enabled Test", 320, 240)
      val chooser = FontChooser.create(win)
      chooser.isEnabled shouldBe true
      chooser.setEnabled(false)
      chooser.isEnabled shouldBe false
      chooser.setEnabled(true)
      chooser.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Font Visible Test", 320, 240)
      val chooser = FontChooser.create(win)
      chooser.isVisible shouldBe true
      chooser.setVisible(false)
      chooser.isVisible shouldBe false
      chooser.setVisible(true)
      chooser.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Font Bounds Test", 320, 240)
      val chooser = FontChooser.create(win, Rectangle(10, 20, 200, 28))

      val b = chooser.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 200
      b.height shouldBe 28

      chooser.setBounds(Rectangle(30, 40, 220, 32))
      val moved = chooser.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 220
      moved.height shouldBe 32

  it should "fire a font-change event when the user changes the font" in:
    startApp()
    onUi:
      val win = Window.create("Font SelEvent Test", 320, 240)
      val chooser = FontChooser.create(win)
      chooser.font = Helvetica12

      var fired = 0
      var seenId = -1L
      var seenOld = Font("", 0.0)
      var seenNew = Font("", 0.0)
      chooser.onFontChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldFont
        seenNew = e.newFont

      Ui.simulateFontChooserChange(chooser, Arial14)

      fired shouldBe 1
      seenId shouldBe chooser.id
      seenOld shouldBe Helvetica12
      seenNew shouldBe Arial14
      chooser.font shouldBe Arial14

  it should "chain old and new fonts across successive changes" in:
    startApp()
    onUi:
      val win = Window.create("Font Chain Test", 320, 240)
      val chooser = FontChooser.create(win)
      chooser.font = Helvetica12

      val seen = new java.util.ArrayList[(Font, Font)]()
      chooser.onFontChanged: e =>
        seen.add((e.oldFont, e.newFont))

      Ui.simulateFontChooserChange(chooser, Arial14)
      Ui.simulateFontChooserChange(chooser, Helvetica12)

      seen.size() shouldBe 2
      seen.get(0) shouldBe ((Helvetica12, Arial14))
      seen.get(1) shouldBe ((Arial14, Helvetica12))

  it should "not fire an event when the font is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Font Silent Test", 320, 240)
      val chooser = FontChooser.create(win)

      val fired = new AtomicInteger(0)
      chooser.onFontChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      chooser.font = Helvetica12
      fired.get() shouldBe 0
      chooser.font shouldBe Helvetica12

      // Neither does writing the text.
      chooser.text = "Arial 14.0"
      fired.get() shouldBe 0
      chooser.font shouldBe Arial14

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Font MultiListener Test", 320, 240)
      val chooser = FontChooser.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      chooser.onFontChanged(_ => first.incrementAndGet())
      chooser.onFontChanged(_ => second.incrementAndGet())

      Ui.simulateFontChooserChange(chooser, Arial14)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Font Off Test", 320, 240)
      val chooser = FontChooser.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = chooser.onFontChanged(_ => kept.incrementAndGet())
      val removedSub = chooser.onFontChanged(_ => removed.incrementAndGet())

      chooser.offFontChanged(removedSub)

      Ui.simulateFontChooserChange(chooser, Arial14)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      chooser.offFontChanged(keptSub)
      Ui.simulateFontChooserChange(chooser, Helvetica12)

      kept.get() shouldBe 1

  it should "not fire an event for a different font chooser" in:
    startApp()
    onUi:
      val win = Window.create("Font Isolation Test", 320, 320)
      val a = FontChooser.create(win, Rectangle(20, 240, 200, 28))
      val b = FontChooser.create(win, Rectangle(20, 190, 200, 28))

      val hits = new AtomicInteger(0)
      a.onFontChanged(_ => hits.incrementAndGet())

      Ui.simulateFontChooserChange(b, Arial14)
      hits.get() shouldBe 0

      Ui.simulateFontChooserChange(a, Arial14)
      hits.get() shouldBe 1

  it should "coexist with a combo box, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Font MixedWidgets Test", 320, 360)
      val chooser = FontChooser.create(win, Rectangle(20, 280, 200, 28))
      val combo = ComboBox.create(Seq("Milk", "Water"), win, Rectangle(20, 220, 200, 28))
      val label = Label.create("pick a drink", win, Rectangle(20, 190, 200, 24))
      val box = CheckBox.create("extra hot", win, Rectangle(20, 160, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 100, 140, 40))

      chooser.font = Helvetica12
      combo.onSelectionChanged(e => label.text = s"chose ${combo.items(e.selectedIndex)}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      // The chooser holds its font while the other widgets stay interactive.
      Ui.simulateComboBoxSelect(combo, 1)
      label.text shouldBe "chose Water"
      chooser.font shouldBe Helvetica12