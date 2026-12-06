package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle
import osui.common.UiTextField

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed password field against a real AppKit
 * `NSSecureTextField`: text (reported unmasked — masking is a rendering
 * concern of the native widget), placeholder, editability,
 * enabled/visibility, bounds, and the text-change event carrying both old
 * and new values.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class PasswordFieldSpec extends AnyFlatSpec with Matchers:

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

  /** Drive a text edit through the native layer as if the user typed. */
  private def editField(field: PasswordField, value: String): Unit =
    onUi(Ui.simulatePasswordFieldEdit(field, value))

  "PasswordField" should "create a secure native field with the given text" in:
    startApp()
    onUi:
      val win = Window.create("Password Field Test", 320, 200)
      val field = PasswordField.create("hunter2", win)
      // The Scala API reports the real text; masking is rendering only.
      field.text shouldBe "hunter2"
      field.id should not be 0L
      // Editable distinguishes it from a Label.
      field.isEditable shouldBe true
      // It is a text field with the secure echo.
      field shouldBe a[UiTextField]

  it should "update and read back its text" in:
    startApp()
    onUi:
      val win = Window.create("PF Text Test", 320, 200)
      val field = PasswordField.create("initial", win)
      field.text = "written from scala"
      field.text shouldBe "written from scala"

  it should "round-trip empty, spaced and unicode text" in:
    startApp()
    onUi:
      val win = Window.create("PF Unicode Test", 320, 200)
      val field = PasswordField.create("x", win)

      field.text = ""
      field.text shouldBe ""

      field.text = "  padded  "
      field.text shouldBe "  padded  "

      field.text = "héllo — 世界 ✅"
      field.text shouldBe "héllo — 世界 ✅"

  it should "round-trip its placeholder" in:
    startApp()
    onUi:
      val win = Window.create("PF Placeholder Test", 320, 200)
      val field = PasswordField.create("", win, placeholder = "Type your password")
      field.placeholder shouldBe "Type your password"

      field.placeholder = "Something else"
      field.placeholder shouldBe "Something else"

  it should "leave the placeholder empty when none is supplied" in:
    startApp()
    onUi:
      val win = Window.create("PF Placeholder Default", 320, 200)
      val field = PasswordField.create("value", win)
      field.placeholder shouldBe ""

  it should "toggle editability" in:
    startApp()
    onUi:
      val win = Window.create("PF Editable Test", 320, 200)
      val field = PasswordField.create("read only?", win)
      field.isEditable shouldBe true
      field.setEditable(false)
      field.isEditable shouldBe false
      field.setEditable(true)
      field.isEditable shouldBe true

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("PF Enabled Test", 320, 200)
      val field = PasswordField.create("secret", win)
      field.isEnabled shouldBe true
      field.setEnabled(false)
      field.isEnabled shouldBe false
      field.setEnabled(true)
      field.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("PF Visible Test", 320, 200)
      val field = PasswordField.create("secret", win)
      field.isVisible shouldBe true
      field.setVisible(false)
      field.isVisible shouldBe false
      field.setVisible(true)
      field.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("PF Bounds Test", 320, 200)
      val field = PasswordField.create("secret", win, Rectangle(10, 20, 220, 28))

      val b = field.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 220
      b.height shouldBe 28

      field.setBounds(Rectangle(30, 40, 240, 32))
      val moved = field.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 240
      moved.height shouldBe 32

  it should "fire a text-change event carrying the old and new values" in:
    startApp()
    onUi:
      val win = Window.create("PF Change Test", 320, 200)
      val field = PasswordField.create("first", win)

      var fired = 0
      var seenId = -1L
      var seenOld = ""
      var seenNew = ""
      field.onTextChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldValue
        seenNew = e.newValue

      Ui.simulatePasswordFieldEdit(field, "second")

      fired shouldBe 1
      seenId shouldBe field.id
      seenOld shouldBe "first"
      seenNew shouldBe "second"

  it should "chain old values across successive edits" in:
    startApp()
    onUi:
      val win = Window.create("PF Chain Test", 320, 200)
      val field = PasswordField.create("a", win)

      val pairs = scala.collection.mutable.ArrayBuffer.empty[(String, String)]
      field.onTextChanged(e => pairs += ((e.oldValue, e.newValue)))

      Ui.simulatePasswordFieldEdit(field, "b")
      Ui.simulatePasswordFieldEdit(field, "c")

      pairs.toList shouldBe List(("a", "b"), ("b", "c"))

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("PF Multi Listener", 320, 200)
      val field = PasswordField.create("x", win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      field.onTextChanged(_ => first.incrementAndGet())
      field.onTextChanged(_ => second.incrementAndGet())

      Ui.simulatePasswordFieldEdit(field, "y")

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("PF Off Test", 320, 200)
      val field = PasswordField.create("x", win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = field.onTextChanged(_ => kept.incrementAndGet())
      val removedSub = field.onTextChanged(_ => removed.incrementAndGet())

      field.offTextChanged(removedSub)

      Ui.simulatePasswordFieldEdit(field, "y")

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      field.offTextChanged(keptSub)
      Ui.simulatePasswordFieldEdit(field, "z")

      kept.get() shouldBe 1

  it should "not fire events for a different field" in:
    startApp()
    onUi:
      val win = Window.create("PF Isolation Test", 320, 200)
      val a = PasswordField.create("A", win)
      val b = PasswordField.create("B", win)

      val hits = new AtomicInteger(0)
      a.onTextChanged(_ => hits.incrementAndGet())

      Ui.simulatePasswordFieldEdit(b, "changed")
      hits.get() shouldBe 0

      Ui.simulatePasswordFieldEdit(a, "changed")
      hits.get() shouldBe 1

  it should "not report an event when a programmatic write happens" in:
    startApp()
    onUi:
      val win = Window.create("PF Silent Write", 320, 200)
      val field = PasswordField.create("one", win)

      val hits = new AtomicInteger(0)
      field.onTextChanged(_ => hits.incrementAndGet())

      // Writing from Scala is not a user edit and must stay silent, but the
      // next edit still has to see "two" as its old value.
      field.text = "two"
      hits.get() shouldBe 0

      var seenOld = ""
      field.onTextChanged(e => seenOld = e.oldValue)
      Ui.simulatePasswordFieldEdit(field, "three")
      seenOld shouldBe "two"

  it should "coexist with a label and a button in one window" in:
    startApp()
    onUi:
      val win = Window.create("PF Mixed Widgets", 320, 240)
      val field = PasswordField.create("", win, Rectangle(20, 140, 200, 28), placeholder = "password")
      val echo = Label.create("nothing yet", win, Rectangle(20, 100, 200, 24))
      val submit = Button.create("Submit", win, Rectangle(20, 50, 140, 40))

      field.onTextChanged(e => echo.text = s"${e.newValue.length} characters")
      submit.onAction(_ => ())

      Ui.simulatePasswordFieldEdit(field, "typed")
      echo.text shouldBe "5 characters"
      field.text shouldBe "typed"