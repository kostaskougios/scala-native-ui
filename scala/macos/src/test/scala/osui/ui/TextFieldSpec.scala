package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.{Rectangle, ValueChangeEvent}

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

/**
 * Verifies the JNI-backed text field against a real AppKit `NSTextField` in
 * its editable style: text, placeholder, editability, enabled/visibility,
 * bounds, and the text-change event carrying both old and new values.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class TextFieldSpec extends AnyFlatSpec with Matchers {

   private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory {
     def newThread(r: Runnable): Thread = {
       val t = new Thread(r, "osui-test-ui")
       t.setDaemon(true)
       t
     }
   })

   /** Run `body` on the UI thread, propagating any exception to the caller. */
   private def onUi[T](body: => T): T = {
     val result = new AtomicReference[Any](null)
     val error = new AtomicReference[Throwable](null)
     val latch = new CountDownLatch(1)
     ui.submit(new Runnable {
       def run(): Unit = {
         try { result.set(body) }
         catch { case t: Throwable => error.set(t) }
         finally latch.countDown()
       }
     })
     if (!latch.await(30, TimeUnit.SECONDS)) {
       throw new AssertionError("Timed out waiting for UI thread task")
     }
     val e = error.get()
     if (e != null) throw new RuntimeException(e)
     result.get().asInstanceOf[T]
   }

   /** Boots the shared NSApplication exactly once per JVM. */
   private def startApp(): Long = onUi { Ui.start() }

   /** Drive a text edit through the native layer as if the user typed. */
   private def editField(field: TextField, value: String): Unit =
     onUi { Ui.simulateTextFieldEdit(field, value) }

   "TextField" should "create an editable native field with the given text" in {
     startApp()
     onUi {
       val win = Window.create("Text Field Test", 320, 200)
       val field = TextField.create("hello", win)
       field.text shouldBe "hello"
       field.id should not be 0L
       // Editable distinguishes it from a Label.
       field.isEditable shouldBe true
     }
   }

   it should "update and read back its text" in {
     startApp()
     onUi {
       val win = Window.create("TF Text Test", 320, 200)
       val field = TextField.create("initial", win)
       field.text = "written from scala"
       field.text shouldBe "written from scala"
     }
   }

   it should "round-trip empty, spaced and unicode text" in {
     startApp()
     onUi {
       val win = Window.create("TF Unicode Test", 320, 200)
       val field = TextField.create("x", win)

       field.text = ""
       field.text shouldBe ""

       field.text = "  padded  "
       field.text shouldBe "  padded  "

       field.text = "héllo — 世界 ✅"
       field.text shouldBe "héllo — 世界 ✅"
     }
   }

   it should "round-trip its placeholder" in {
     startApp()
     onUi {
       val win = Window.create("TF Placeholder Test", 320, 200)
       val field = TextField.create("", win, placeholder = "Type your name")
       field.placeholder shouldBe "Type your name"

       field.placeholder = "Something else"
       field.placeholder shouldBe "Something else"
     }
   }

   it should "leave the placeholder empty when none is supplied" in {
     startApp()
     onUi {
       val win = Window.create("TF Placeholder Default", 320, 200)
       val field = TextField.create("value", win)
       field.placeholder shouldBe ""
     }
   }

   it should "toggle editability" in {
     startApp()
     onUi {
       val win = Window.create("TF Editable Test", 320, 200)
       val field = TextField.create("read only?", win)
       field.isEditable shouldBe true
       field.setEditable(false)
       field.isEditable shouldBe false
       field.setEditable(true)
       field.isEditable shouldBe true
     }
   }

   it should "toggle enabled state" in {
     startApp()
     onUi {
       val win = Window.create("TF Enabled Test", 320, 200)
       val field = TextField.create("Click", win)
       field.isEnabled shouldBe true
       field.setEnabled(false)
       field.isEnabled shouldBe false
       field.setEnabled(true)
       field.isEnabled shouldBe true
     }
   }

   it should "report and change its visibility" in {
     startApp()
     onUi {
       val win = Window.create("TF Visible Test", 320, 200)
       val field = TextField.create("Click", win)
       field.isVisible shouldBe true
       field.setVisible(false)
       field.isVisible shouldBe false
       field.setVisible(true)
       field.isVisible shouldBe true
     }
   }

   it should "round-trip its bounds through the native layer" in {
     startApp()
     onUi {
       val win = Window.create("TF Bounds Test", 320, 200)
       val field = TextField.create("Click", win, Rectangle(10, 20, 220, 28))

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
     }
   }

   it should "fire a text-change event carrying the old and new values" in {
     startApp()
     onUi {
       val win = Window.create("TF Change Test", 320, 200)
       val field = TextField.create("first", win)

       var fired = 0
       var seenId = -1L
       var seenOld = ""
       var seenNew = ""
       field.onTextChanged((e: ValueChangeEvent) => {
         fired += 1
         seenId = e.componentId
         seenOld = e.oldValue
         seenNew = e.newValue
       })

       Ui.simulateTextFieldEdit(field, "second")

       fired shouldBe 1
       seenId shouldBe field.id
       seenOld shouldBe "first"
       seenNew shouldBe "second"
     }
   }

   it should "chain old values across successive edits" in {
     startApp()
     onUi {
       val win = Window.create("TF Chain Test", 320, 200)
       val field = TextField.create("a", win)

       val pairs = scala.collection.mutable.ArrayBuffer.empty[(String, String)]
       field.onTextChanged(e => pairs += ((e.oldValue, e.newValue)))

       Ui.simulateTextFieldEdit(field, "b")
       Ui.simulateTextFieldEdit(field, "c")

       pairs.toList shouldBe List(("a", "b"), ("b", "c"))
     }
   }

   it should "notify every registered listener exactly once" in {
     startApp()
     onUi {
       val win = Window.create("TF Multi Listener", 320, 200)
       val field = TextField.create("x", win)

       val first = new AtomicInteger(0)
       val second = new AtomicInteger(0)
       field.onTextChanged(_ => first.incrementAndGet())
       field.onTextChanged(_ => second.incrementAndGet())

       Ui.simulateTextFieldEdit(field, "y")

       first.get() shouldBe 1
       second.get() shouldBe 1
     }
   }

   it should "stop notifying a listener that has been removed" in {
     startApp()
     onUi {
       val win = Window.create("TF Off Test", 320, 200)
       val field = TextField.create("x", win)

       val kept = new AtomicInteger(0)
       val removed = new AtomicInteger(0)
       val keptSub = field.onTextChanged(_ => kept.incrementAndGet())
       val removedSub = field.onTextChanged(_ => removed.incrementAndGet())

       field.offTextChanged(removedSub)

       Ui.simulateTextFieldEdit(field, "y")

       kept.get() shouldBe 1
       removed.get() shouldBe 0

       field.offTextChanged(keptSub)
       Ui.simulateTextFieldEdit(field, "z")

       kept.get() shouldBe 1
     }
   }

   it should "not fire events for a different field" in {
     startApp()
     onUi {
       val win = Window.create("TF Isolation Test", 320, 200)
       val a = TextField.create("A", win)
       val b = TextField.create("B", win)

       val hits = new AtomicInteger(0)
       a.onTextChanged(_ => hits.incrementAndGet())

       Ui.simulateTextFieldEdit(b, "changed")
       hits.get() shouldBe 0

       Ui.simulateTextFieldEdit(a, "changed")
       hits.get() shouldBe 1
     }
   }

   it should "not report an event when a programmatic write happens" in {
     startApp()
     onUi {
       val win = Window.create("TF Silent Write", 320, 200)
       val field = TextField.create("one", win)

       val hits = new AtomicInteger(0)
       field.onTextChanged(_ => hits.incrementAndGet())

       // Writing from Scala is not a user edit and must stay silent, but the
       // next edit still has to see "two" as its old value.
       field.text = "two"
       hits.get() shouldBe 0

       var seenOld = ""
       field.onTextChanged(e => seenOld = e.oldValue)
       Ui.simulateTextFieldEdit(field, "three")
       seenOld shouldBe "two"
     }
   }

   it should "coexist with a label and a button in one window" in {
     startApp()
     onUi {
       val win = Window.create("TF Mixed Widgets", 320, 240)
       val field = TextField.create("", win, Rectangle(20, 140, 200, 28), placeholder = "name")
       val echo = Label.create("nothing yet", win, Rectangle(20, 100, 200, 24))
       val submit = Button.create("Submit", win, Rectangle(20, 50, 140, 40))

       field.onTextChanged(e => echo.text = e.newValue)
       submit.onAction(_ => ())

       Ui.simulateTextFieldEdit(field, "typed")
       echo.text shouldBe "typed"
       field.text shouldBe "typed"
     }
   }
}