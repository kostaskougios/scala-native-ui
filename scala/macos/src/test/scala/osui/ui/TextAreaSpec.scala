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
 * Verifies the JNI-backed text area against a real AppKit `NSTextView` inside
 * an `NSScrollView`: multi-line text, editability, enabled/visibility, bounds,
 * and the text-change event carrying both old and new values.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class TextAreaSpec extends AnyFlatSpec with Matchers:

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

  "TextArea" should "create a multi-line native area with the given text" in:
    startApp()
    onUi:
      val win = Window.create("Text Area Test", 400, 300)
      val area = TextArea.create("line one\nline two", win)
      area.text shouldBe "line one\nline two"
      area.id should not be 0L
      // Editable distinguishes it from a Label.
      area.isEditable shouldBe true

  it should "update and read back its multi-line text" in:
    startApp()
    onUi:
      val win = Window.create("TA Text Test", 400, 300)
      val area = TextArea.create("initial", win)
      val multi = "first line\nsecond line\nthird line"
      area.text = multi
      area.text shouldBe multi

  it should "round-trip empty, spaced and unicode text" in:
    startApp()
    onUi:
      val win = Window.create("TA Unicode Test", 400, 300)
      val area = TextArea.create("x", win)

      area.text = ""
      area.text shouldBe ""

      area.text = "  padded  \n  also padded  "
      area.text shouldBe "  padded  \n  also padded  "

      area.text = "héllo — 世界 ✅\nsecond line ☕"
      area.text shouldBe "héllo — 世界 ✅\nsecond line ☕"

  it should "toggle editability" in:
    startApp()
    onUi:
      val win = Window.create("TA Editable Test", 400, 300)
      val area = TextArea.create("read only?", win)
      area.isEditable shouldBe true
      area.setEditable(false)
      area.isEditable shouldBe false
      area.setEditable(true)
      area.isEditable shouldBe true

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("TA Enabled Test", 400, 300)
      val area = TextArea.create("type here", win)
      area.isEnabled shouldBe true
      area.setEnabled(false)
      area.isEnabled shouldBe false
      area.setEnabled(true)
      area.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("TA Visible Test", 400, 300)
      val area = TextArea.create("type here", win)
      area.isVisible shouldBe true
      area.setVisible(false)
      area.isVisible shouldBe false
      area.setVisible(true)
      area.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("TA Bounds Test", 400, 300)
      val area = TextArea.create("type here", win, Rectangle(10, 20, 300, 120))

      val b = area.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 300
      b.height shouldBe 120

      area.setBounds(Rectangle(30, 40, 320, 150))
      val moved = area.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 320
      moved.height shouldBe 150

  it should "fire a text-change event carrying the old and new values" in:
    startApp()
    onUi:
      val win = Window.create("TA Change Test", 400, 300)
      val area = TextArea.create("first", win)

      var fired = 0
      var seenId = -1L
      var seenOld = ""
      var seenNew = ""
      area.onTextChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldValue
        seenNew = e.newValue

      Ui.simulateTextAreaEdit(area, "second")

      fired shouldBe 1
      seenId shouldBe area.id
      seenOld shouldBe "first"
      seenNew shouldBe "second"

  it should "fire a text-change event through the real editing path" in:
    startApp()
    onUi:
      val win = Window.create("TA Real Path Test", 400, 300)
      val area = TextArea.create("hello", win)

      val pairs = scala.collection.mutable.ArrayBuffer.empty[(String, String)]
      area.onTextChanged(e => pairs += ((e.oldValue, e.newValue)))

      // Drive AppKit's real editing entry point (insertText:) rather than the
      // simulated replace path, so the NSTextViewDelegate hook — which no other
      // test exercises — is genuinely run end to end. (The use-after-free that
      // crashed the example is *not* reliably reproducible from here: a freed
      // block that happens not to be reused reads back the stale value, so this
      // guards the real path's behaviour rather than the UAF itself.)
      Ui.simulateTextAreaType(area, "X")

      pairs.toList shouldBe List(("hello", "helloX"))

  it should "chain old values across successive edits" in:
    startApp()
    onUi:
      val win = Window.create("TA Chain Test", 400, 300)
      val area = TextArea.create("a", win)

      val pairs = scala.collection.mutable.ArrayBuffer.empty[(String, String)]
      area.onTextChanged(e => pairs += ((e.oldValue, e.newValue)))

      Ui.simulateTextAreaEdit(area, "b")
      Ui.simulateTextAreaEdit(area, "c")

      pairs.toList shouldBe List(("a", "b"), ("b", "c"))

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("TA Multi Listener", 400, 300)
      val area = TextArea.create("x", win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      area.onTextChanged(_ => first.incrementAndGet())
      area.onTextChanged(_ => second.incrementAndGet())

      Ui.simulateTextAreaEdit(area, "y")

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("TA Off Test", 400, 300)
      val area = TextArea.create("x", win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = area.onTextChanged(_ => kept.incrementAndGet())
      val removedSub = area.onTextChanged(_ => removed.incrementAndGet())

      area.offTextChanged(removedSub)

      Ui.simulateTextAreaEdit(area, "y")

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      area.offTextChanged(keptSub)
      Ui.simulateTextAreaEdit(area, "z")

      kept.get() shouldBe 1

  it should "not fire events for a different area" in:
    startApp()
    onUi:
      val win = Window.create("TA Isolation Test", 400, 300)
      val a = TextArea.create("A", win)
      val b = TextArea.create("B", win)

      val hits = new AtomicInteger(0)
      a.onTextChanged(_ => hits.incrementAndGet())

      Ui.simulateTextAreaEdit(b, "changed")
      hits.get() shouldBe 0

      Ui.simulateTextAreaEdit(a, "changed")
      hits.get() shouldBe 1

  it should "not report an event when a programmatic write happens" in:
    startApp()
    onUi:
      val win = Window.create("TA Silent Write", 400, 300)
      val area = TextArea.create("one", win)

      val hits = new AtomicInteger(0)
      area.onTextChanged(_ => hits.incrementAndGet())

      // Writing from Scala is not a user edit and must stay silent, but the
      // next edit still has to see "two" as its old value.
      area.text = "two"
      hits.get() shouldBe 0

      var seenOld = ""
      area.onTextChanged(e => seenOld = e.oldValue)
      Ui.simulateTextAreaEdit(area, "three")
      seenOld shouldBe "two"

  it should "coexist with a label and a button in one window" in:
    startApp()
    onUi:
      val win = Window.create("TA Mixed Widgets", 400, 320)
      val area = TextArea.create("notes", win, Rectangle(20, 160, 300, 120))
      val echo = Label.create("nothing yet", win, Rectangle(20, 120, 300, 24))
      val submit = Button.create("Submit", win, Rectangle(20, 60, 140, 40))

      area.onTextChanged(e => echo.text = e.newValue.take(20))
      submit.onAction(_ => ())

      Ui.simulateTextAreaEdit(area, "typed into the area")
      echo.text shouldBe "typed into the area"
      area.text shouldBe "typed into the area"