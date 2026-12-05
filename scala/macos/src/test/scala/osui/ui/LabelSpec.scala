package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.{Alignment, Rectangle}

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

/**
 * Verifies the JNI-backed label against a real AppKit `NSTextField` (label
 * style), exercising text, enabled/visibility, bounds, alignment and the
 * single/multi-line switch.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class LabelSpec extends AnyFlatSpec with Matchers {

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

   "Label" should "create a native label with the given text" in {
     startApp()
     onUi {
       val win = Window.create("Label Test", 320, 200)
       val lbl = Label.create("Status", win)
       lbl.text shouldBe "Status"
       lbl.id should not be 0L
     }
   }

   it should "update and read back its text" in {
     startApp()
     onUi {
       val win = Window.create("Label Text Test", 320, 200)
       val lbl = Label.create("Ready", win)
       lbl.text = "Loading..."
       lbl.text shouldBe "Loading..."
     }
   }

   it should "round-trip empty and unicode text" in {
     startApp()
     onUi {
       val win = Window.create("Label Unicode Test", 320, 200)
       val lbl = Label.create("initial", win)

       lbl.text = ""
       lbl.text shouldBe ""

       lbl.text = "héllo — 世界 ✅"
       lbl.text shouldBe "héllo — 世界 ✅"
     }
   }

   it should "toggle enabled state" in {
     startApp()
     onUi {
       val win = Window.create("Label Enabled Test", 320, 200)
       val lbl = Label.create("Status", win)
       lbl.isEnabled shouldBe true
       lbl.setEnabled(false)
       lbl.isEnabled shouldBe false
       lbl.setEnabled(true)
       lbl.isEnabled shouldBe true
     }
   }

   it should "report and change its visibility" in {
     startApp()
     onUi {
       val win = Window.create("Label Visible Test", 320, 200)
       val lbl = Label.create("Status", win)
       lbl.isVisible shouldBe true
       lbl.setVisible(false)
       lbl.isVisible shouldBe false
       lbl.setVisible(true)
       lbl.isVisible shouldBe true
     }
   }

   it should "round-trip its bounds through the native layer" in {
     startApp()
     onUi {
       val win = Window.create("Label Bounds Test", 320, 200)
       val lbl = Label.create("Status", win, Rectangle(10, 20, 200, 24))

       val b = lbl.bounds
       b.x shouldBe 10
       b.y shouldBe 20
       b.width shouldBe 200
       b.height shouldBe 24

       lbl.setBounds(Rectangle(30, 40, 240, 30))
       val moved = lbl.bounds
       moved.x shouldBe 30
       moved.y shouldBe 40
       moved.width shouldBe 240
       moved.height shouldBe 30
     }
   }

   it should "accept an alignment at creation and change it afterwards" in {
     startApp()
     onUi {
       val win = Window.create("Label Align Test", 320, 200)
       val lbl = Label.create("Status", win, Label.DefaultBounds, Alignment.Center)
       lbl.alignment shouldBe Alignment.Center

       lbl.alignment = Alignment.End
       lbl.alignment shouldBe Alignment.End

       lbl.alignment = Alignment.Start
       lbl.alignment shouldBe Alignment.Start
     }
   }

   it should "default to a single non-wrapping line" in {
     startApp()
     onUi {
       val win = Window.create("Label Lines Default", 320, 200)
       val lbl = Label.create("Status", win)
       lbl.maxLines shouldBe 1
       lbl.isMultiline shouldBe false
     }
   }

   it should "switch between single-line and multi-line" in {
     startApp()
     onUi {
       val win = Window.create("Label Lines Test", 320, 200)
       val lbl = Label.create("one", win)

       lbl.maxLines = 3
       lbl.maxLines shouldBe 3
       lbl.isMultiline shouldBe true

       // 0 means unlimited / word-wrapped.
       lbl.maxLines = 0
       lbl.maxLines shouldBe 0
       lbl.isMultiline shouldBe true

       lbl.maxLines = 1
       lbl.maxLines shouldBe 1
       lbl.isMultiline shouldBe false
     }
   }

   it should "survive a long multi-line text without losing content" in {
     startApp()
     onUi {
       val win = Window.create("Label Multiline Content", 320, 200)
       val lbl = Label.create("short", win)
       lbl.maxLines = 0
       val long = (1 to 200).map(i => s"line $i").mkString("\n")
       lbl.text = long
       lbl.text shouldBe long
     }
   }

   it should "coexist with a button in the same window" in {
     startApp()
     onUi {
       val win = Window.create("Label Plus Button", 320, 200)
       val lbl = Label.create("0 clicks", win, Rectangle(20, 120, 200, 24))
       val btn = Button.create("Click", win, Rectangle(20, 60, 140, 40))

       val clicks = new AtomicInteger(0)
       btn.onAction(_ => {
         val n = clicks.incrementAndGet()
         lbl.text = s"$n clicks"
       })

       Ui.simulateClick(btn)
       Ui.simulateClick(btn)

       clicks.get() shouldBe 2
       lbl.text shouldBe "2 clicks"
     }
   }
}