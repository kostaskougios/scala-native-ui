package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.{ActionEvent, Rectangle}

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

/**
 * Verifies the JNI-backed button against a real AppKit `NSButton`.
 *
 * The suite is written against the OS-neutral `osui.ui` API — exactly the API
 * an application uses — so it doubles as proof that the public names are
 * platform-independent.
 *
 * AppKit is not thread-safe, so every UI operation is pinned onto one
 * dedicated daemon thread and any throwable is rethrown on the test thread so
 * failures are never silently swallowed.
 */
class ButtonSpec extends AnyFlatSpec with Matchers {

   // One persistent UI thread for the whole suite.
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

   "Button" should "create a native button with the given title" in {
     startApp()
     onUi {
       val win = Window.create("Test", 320, 200)
       val btn = Button.create("Hello", win)
       btn.text shouldBe "Hello"
       btn.id should not be 0L
     }
   }

   it should "update and read back its title" in {
     startApp()
     onUi {
       val win = Window.create("Title Test", 320, 200)
       val btn = Button.create("Start", win)
       btn.text = "Updated"
       btn.text shouldBe "Updated"
     }
   }

   it should "toggle enabled state" in {
     startApp()
     onUi {
       val win = Window.create("Enabled Test", 320, 200)
       val btn = Button.create("Click", win)
       btn.isEnabled shouldBe true
       btn.setEnabled(false)
       btn.isEnabled shouldBe false
       btn.setEnabled(true)
       btn.isEnabled shouldBe true
     }
   }

   it should "report and change its visibility" in {
     startApp()
     onUi {
       val win = Window.create("Visible Test", 320, 200)
       val btn = Button.create("Click", win)
       btn.isVisible shouldBe true
       btn.setVisible(false)
       btn.isVisible shouldBe false
       btn.setVisible(true)
       btn.isVisible shouldBe true
     }
   }

   it should "round-trip its bounds through the native layer" in {
     startApp()
     onUi {
       val win = Window.create("Bounds Test", 320, 200)
       val btn = Button.create("Click", win, Rectangle(10, 20, 120, 30))
       val b = btn.bounds
       b.width shouldBe 120
       b.height shouldBe 30

       btn.setBounds(Rectangle(30, 40, 100, 50))
       val moved = btn.bounds
       moved.x shouldBe 30
       moved.y shouldBe 40
       moved.width shouldBe 100
       moved.height shouldBe 50
     }
   }

   it should "invoke the action callback when the native click is fired" in {
     startApp()
     onUi {
       val win = Window.create("Click Test", 320, 200)
       val btn = Button.create("Click", win)

       var fired = 0
       var seenId = -1L
       var seenText = ""
       btn.onAction((e: ActionEvent) => {
         fired += 1
         seenId = e.componentId
         seenText = e.actionName
       })

       Ui.simulateClick(btn)

       fired shouldBe 1
       seenId shouldBe btn.id
       seenText shouldBe "Click"
     }
   }

   it should "not fire events for a different button" in {
     startApp()
     onUi {
       val win = Window.create("Isolation Test", 320, 200)
       val a = Button.create("A", win)
       val b = Button.create("B", win)

       val hits = new AtomicInteger(0)
       a.onAction(_ => hits.incrementAndGet())

       Ui.simulateClick(b)
       hits.get() shouldBe 0

       Ui.simulateClick(a)
       hits.get() shouldBe 1
     }
   }

   it should "notify every registered listener exactly once" in {
     startApp()
     onUi {
       val win = Window.create("Multi Listener Test", 320, 200)
       val btn = Button.create("Click", win)

       val first = new AtomicInteger(0)
       val second = new AtomicInteger(0)
       btn.onAction(_ => first.incrementAndGet())
       btn.onAction(_ => second.incrementAndGet())

       Ui.simulateClick(btn)

       first.get() shouldBe 1
       second.get() shouldBe 1
     }
   }

   it should "stop notifying a listener that has been removed" in {
     startApp()
     onUi {
       val win = Window.create("Off Test", 320, 200)
       val btn = Button.create("Click", win)

       val kept = new AtomicInteger(0)
       val removed = new AtomicInteger(0)
       val keptSub = btn.onAction(_ => kept.incrementAndGet())
       val removedSub = btn.onAction(_ => removed.incrementAndGet())

       btn.offAction(removedSub)

       Ui.simulateClick(btn)

       kept.get() shouldBe 1
       removed.get() shouldBe 0

       btn.offAction(keptSub)
       Ui.simulateClick(btn)

       kept.get() shouldBe 1
     }
   }
}