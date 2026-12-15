package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.KeyModifiers
import osui.common.Rgb
import osui.common.TextRange

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the editing and presentation surface a text area carries for an
 * editor built on it, against a real AppKit `NSTextView`: the selection
 * (read, write, clamped to the document), insertion at the caret (reported like
 * any other edit, replacing the selection when there is one), the caret's
 * screen rectangle, per-range highlighting (presentation only — it never
 * touches the text and fires nothing), and the key events the focused view
 * reports.
 *
 * The caret rectangle is the one piece a headless suite cannot pin down — its
 * coordinates depend on layout the test JVM does not drive — so it is exercised
 * as a smoke test (the call completes and returns a rectangle). Everything else
 * is deterministic and asserted exactly.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class TextAreaEditingSpec extends AnyFlatSpec with Matchers:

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

  /** Two sRGB components agree within a small tolerance. */
  private def close(a: Double, b: Double): Boolean = math.abs(a - b) < 0.001

  "TextArea selection" should "read back the selection it was given" in:
    startApp()
    onUi:
      val win = Window.create("TA Sel Test", 400, 300)
      val area = TextArea.create("hello world", win)

      area.setSelection(0, 5)
      area.selection shouldBe TextRange(0, 5)

      area.setSelection(6, 11)
      area.selection shouldBe TextRange(6, 11)

  it should "clamp out-of-range values to the document" in:
    startApp()
    onUi:
      val win = Window.create("TA Sel Clamp Test", 400, 300)
      val area = TextArea.create("hello", win)

      // Both ends past the document clamp to its bounds.
      area.setSelection(-10, 1000)
      area.selection shouldBe TextRange(0, 5)

      // A caret-only selection has start == end.
      area.setSelection(2, 2)
      area.selection shouldBe TextRange(2, 2)

  it should "start as a caret-only selection" in:
    startApp()
    onUi:
      val win = Window.create("TA Sel Init Test", 400, 300)
      val area = TextArea.create("hello", win)
      // A freshly created area selects nothing.
      area.selection.start shouldBe area.selection.end

  "TextArea insertion" should "insert at the caret and report the edit" in:
    startApp()
    onUi:
      val win = Window.create("TA Ins Test", 400, 300)
      val area = TextArea.create("hello", win)

      var seenOld = ""
      var seenNew = ""
      var fired = 0
      area.onTextChanged: e =>
        fired += 1
        seenOld = e.oldValue
        seenNew = e.newValue

      area.insert(" world")

      area.text shouldBe "hello world"
      fired shouldBe 1
      seenOld shouldBe "hello"
      seenNew shouldBe "hello world"

  it should "replace the selection when there is one" in:
    startApp()
    onUi:
      val win = Window.create("TA Ins Replace Test", 400, 300)
      val area = TextArea.create("hello world", win)

      // Select "hello", then insert: the selection is replaced.
      area.setSelection(0, 5)
      area.insert("GOODBYE")

      area.text shouldBe "GOODBYE world"

  "TextArea caret rect" should "report a rectangle for the caret" in:
    startApp()
    onUi:
      val win = Window.create("TA Caret Test", 400, 300)
      val area = TextArea.create("hello", win)
      area.setSelection(5, 5)
      // The call completes and returns a rectangle; its exact coordinates
      // depend on layout the headless suite does not drive.
      val rect = area.caretRect
      rect.width should be >= 0
      rect.height should be >= 0

  "TextArea highlighting" should "leave the text untouched and fire nothing" in:
    startApp()
    onUi:
      val win = Window.create("TA Hi Test", 400, 300)
      val area = TextArea.create("hello world", win)

      var fired = 0
      area.onTextChanged(_ => fired += 1)

      // Highlighting is presentation only.
      area.highlightRange(0, 5, Rgb.Red, None, bold = false, italic = false)

      area.text shouldBe "hello world"
      fired shouldBe 0

  it should "accept a background and font traits without changing the text" in:
    startApp()
    onUi:
      val win = Window.create("TA Hi Bg Test", 400, 300)
      val area = TextArea.create("hello", win)

      var fired = 0
      area.onTextChanged(_ => fired += 1)

      area.highlightRange(
        0,
        5,
        Rgb(0.0, 0.0, 0.0),
        Some(Rgb(1.0, 1.0, 0.0)),
        bold = true,
        italic = true
      )

      area.text shouldBe "hello"
      fired shouldBe 0

  it should "clamp an out-of-range highlight without failing" in:
    startApp()
    onUi:
      val win = Window.create("TA Hi Clamp Test", 400, 300)
      val area = TextArea.create("hello", win)
      // A range past the document is clamped; the call must not fail.
      area.highlightRange(3, 100, Rgb.Red, None, bold = false, italic = false)
      area.text shouldBe "hello"

  it should "clear the highlighting without changing the text" in:
    startApp()
    onUi:
      val win = Window.create("TA Hi Clear Test", 400, 300)
      val area = TextArea.create("hello world", win)

      var fired = 0
      area.onTextChanged(_ => fired += 1)

      area.highlightRange(0, 5, Rgb.Red, None, bold = false, italic = false)
      // Clearing is presentation only and clamps like highlighting does.
      area.clearHighlighting(0, 100)

      area.text shouldBe "hello world"
      fired shouldBe 0

  "TextArea key events" should "fire a key-down event carrying id, key, keycode and modifiers" in:
    startApp()
    onUi:
      val win = Window.create("TA KeyDown Test", 400, 300)
      val area = TextArea.create("hello", win)

      val fired = new AtomicInteger(0)
      val seenId = new AtomicReference[Long](-1L)
      val seenKey = new AtomicReference[String]("")
      val seenCode = new AtomicReference[Int](-1)
      val seenMods = new AtomicReference[Int](-1)
      area.onKeyDown: e =>
        fired.incrementAndGet()
        seenId.set(e.componentId)
        seenKey.set(e.key)
        seenCode.set(e.keyCode)
        seenMods.set(e.modifiers)

      Ui.simulateTextAreaKeyDown(area, "a", 0, 0)

      fired.get() shouldBe 1
      seenId.get() shouldBe area.id
      seenKey.get() shouldBe "a"
      seenCode.get() shouldBe 0
      seenMods.get() shouldBe 0

  it should "fire a key-up event" in:
    startApp()
    onUi:
      val win = Window.create("TA KeyUp Test", 400, 300)
      val area = TextArea.create("hello", win)

      val fired = new AtomicInteger(0)
      val seenKey = new AtomicReference[String]("")
      area.onKeyUp: e =>
        fired.incrementAndGet()
        seenKey.set(e.key)

      Ui.simulateTextAreaKeyUp(area, "b", 1, KeyModifiers.Meta)

      fired.get() shouldBe 1
      seenKey.get() shouldBe "b"

  it should "report the modifier keys held for a shortcut" in:
    startApp()
    onUi:
      val win = Window.create("TA KeyMods Test", 400, 300)
      val area = TextArea.create("hello", win)

      val seenMods = new AtomicReference[Int](-1)
      area.onKeyDown(e => seenMods.set(e.modifiers))

      Ui.simulateTextAreaKeyDown(area, "s", 1, KeyModifiers.Meta | KeyModifiers.Shift)

      seenMods.get() shouldBe (KeyModifiers.Meta | KeyModifiers.Shift)

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("TA KeyOff Test", 400, 300)
      val area = TextArea.create("hello", win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = area.onKeyDown(_ => kept.incrementAndGet())
      val removedSub = area.onKeyDown(_ => removed.incrementAndGet())

      area.offKeyDown(removedSub)

      Ui.simulateTextAreaKeyDown(area, "a", 0, 0)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      // Detaching the last listener leaves the area reporting nothing.
      area.offKeyDown(keptSub)
      Ui.simulateTextAreaKeyDown(area, "a", 0, 0)
      kept.get() shouldBe 1

  it should "not fire the down listener for a key-up, nor the up listener for a key-down" in:
    startApp()
    onUi:
      val win = Window.create("TA KeyDir Test", 400, 300)
      val area = TextArea.create("hello", win)

      val downs = new AtomicInteger(0)
      val ups = new AtomicInteger(0)
      area.onKeyDown(_ => downs.incrementAndGet())
      area.onKeyUp(_ => ups.incrementAndGet())

      Ui.simulateTextAreaKeyUp(area, "a", 0, 0)
      downs.get() shouldBe 0
      ups.get() shouldBe 1

      Ui.simulateTextAreaKeyDown(area, "a", 0, 0)
      downs.get() shouldBe 1
      ups.get() shouldBe 1

  it should "not fire events for a different area" in:
    startApp()
    onUi:
      val win = Window.create("TA KeyIso Test", 400, 300)
      val a = TextArea.create("A", win)
      val b = TextArea.create("B", win)

      val hits = new AtomicInteger(0)
      a.onKeyDown(_ => hits.incrementAndGet())

      Ui.simulateTextAreaKeyDown(b, "a", 0, 0)
      hits.get() shouldBe 0

      Ui.simulateTextAreaKeyDown(a, "a", 0, 0)
      hits.get() shouldBe 1

  "TextArea surface palette" should "round-trip its background colour" in:
    startApp()
    onUi:
      val win = Window.create("TA Palette Bg Test", 400, 300)
      val area = TextArea.create("hello", win)

      val bg = Rgb(0.12, 0.24, 0.36, 0.9)
      area.backgroundColor = bg

      // The components cross the JNI boundary and back through sRGB, so they
      // are compared within a small tolerance rather than exactly.
      val read = area.backgroundColor
      close(read.red, bg.red) shouldBe true
      close(read.green, bg.green) shouldBe true
      close(read.blue, bg.blue) shouldBe true
      close(read.alpha, bg.alpha) shouldBe true

  it should "round-trip its default text colour" in:
    startApp()
    onUi:
      val win = Window.create("TA Palette Fg Test", 400, 300)
      val area = TextArea.create("hello", win)

      val fg = Rgb(0.9, 0.85, 0.8, 1.0)
      area.foregroundColor = fg

      val read = area.foregroundColor
      close(read.red, fg.red) shouldBe true
      close(read.green, fg.green) shouldBe true
      close(read.blue, fg.blue) shouldBe true
      close(read.alpha, fg.alpha) shouldBe true

  it should "keep the palette through a highlight-and-clear cycle" in:
    startApp()
    onUi:
      val win = Window.create("TA Palette Hi Test", 400, 300)
      val area = TextArea.create("hello world", win)

      var fired = 0
      area.onTextChanged(_ => fired += 1)

      area.backgroundColor = Rgb(0.1, 0.1, 0.1)
      area.foregroundColor = Rgb(0.9, 0.9, 0.9)
      area.highlightRange(0, 5, Rgb.Red, None, bold = false, italic = false)
      // Clearing restores the area's default drawing — the palette — which is
      // what makes the editor legible; the palette itself must survive.
      area.clearHighlighting(0, 100)

      area.text shouldBe "hello world"
      fired shouldBe 0
      close(area.foregroundColor.red, 0.9) shouldBe true
      close(area.backgroundColor.red, 0.1) shouldBe true

  it should "report drawing colours before a palette is written" in:
    startApp()
    onUi:
      val win = Window.create("TA Palette Default Test", 400, 300)
      val area = TextArea.create("hello", win)

      // No palette of its own yet: the area still reports the colours it
      // draws with rather than failing the call. The exact values depend on
      // the OS appearance, so only their range is pinned down.
      val bg = area.backgroundColor
      val fg = area.foregroundColor
      List(bg.red, bg.green, bg.blue, bg.alpha).foreach:
        c => c should (be >= 0.0 and be <= 1.0)
      List(fg.red, fg.green, fg.blue, fg.alpha).foreach:
        c => c should (be >= 0.0 and be <= 1.0)