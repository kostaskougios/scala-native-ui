package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.{CheckState, Rectangle, ToggleEvent}

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

/**
 * Verifies the JNI-backed check box against a real AppKit `NSButton` in
 * switch mode: title, state (including tri-state), enabled/visibility,
 * bounds, and the toggle event carrying both old and new states.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class CheckBoxSpec extends AnyFlatSpec with Matchers {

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

   /** Toggle the box through the native layer as if the user clicked it. */
   private def toggle(box: CheckBox): Unit =
     onUi { Ui.simulateToggle(box) }

   "CheckBox" should "create a native check box with the given title, unticked" in {
     startApp()
     onUi {
       val win = Window.create("Check Box Test", 320, 200)
       val box = CheckBox.create("Enable logging", win)
       box.text shouldBe "Enable logging"
       box.id should not be 0L
       box.state shouldBe CheckState.Off
       box.isChecked shouldBe false
     }
   }

   it should "create a ticked check box when asked" in {
     startApp()
     onUi {
       val win = Window.create("CB Ticked Test", 320, 200)
       val box = CheckBox.create("Enabled", win, checked = true)
       box.state shouldBe CheckState.On
       box.isChecked shouldBe true
     }
   }

   it should "update and read back its title" in {
     startApp()
     onUi {
       val win = Window.create("CB Title Test", 320, 200)
       val box = CheckBox.create("Original", win)
       box.text = "Renamed"
       box.text shouldBe "Renamed"
     }
   }

   it should "round-trip every state through the native layer" in {
     startApp()
     onUi {
       val win = Window.create("CB State Test", 320, 200)
       val box = CheckBox.create("State", win)

       box.state = CheckState.On
       box.state shouldBe CheckState.On

       box.state = CheckState.Mixed
       box.state shouldBe CheckState.Mixed

       box.state = CheckState.Off
       box.state shouldBe CheckState.Off
     }
   }

   it should "support the mixed (tri-state) value" in {
     startApp()
     onUi {
       val win = Window.create("CB Mixed Support", 320, 200)
       val box = CheckBox.create("Tri", win)
       box.supportsMixedState shouldBe true
     }
   }

   it should "toggle enabled state" in {
     startApp()
     onUi {
       val win = Window.create("CB Enabled Test", 320, 200)
       val box = CheckBox.create("Enabled", win)
       box.isEnabled shouldBe true
       box.setEnabled(false)
       box.isEnabled shouldBe false
       box.setEnabled(true)
       box.isEnabled shouldBe true
     }
   }

   it should "report and change its visibility" in {
     startApp()
     onUi {
       val win = Window.create("CB Visible Test", 320, 200)
       val box = CheckBox.create("Visible", win)
       box.isVisible shouldBe true
       box.setVisible(false)
       box.isVisible shouldBe false
       box.setVisible(true)
       box.isVisible shouldBe true
     }
   }

   it should "round-trip its bounds through the native layer" in {
     startApp()
     onUi {
       val win = Window.create("CB Bounds Test", 320, 200)
       val box = CheckBox.create("Bounds", win, Rectangle(10, 20, 200, 24))

       val b = box.bounds
       b.x shouldBe 10
       b.y shouldBe 20
       b.width shouldBe 200
       b.height shouldBe 24

       box.setBounds(Rectangle(30, 40, 220, 28))
       val moved = box.bounds
       moved.x shouldBe 30
       moved.y shouldBe 40
       moved.width shouldBe 220
       moved.height shouldBe 28
     }
   }

   it should "fire a toggle event carrying the old and new states" in {
     startApp()
     onUi {
       val win = Window.create("CB Toggle Test", 320, 200)
       val box = CheckBox.create("Toggle", win)

       var fired = 0
       var seenId = -1L
       var seenOld: CheckState = null
       var seenNew: CheckState = null
       box.onStateChanged((e: ToggleEvent) => {
         fired += 1
         seenId = e.componentId
         seenOld = e.oldState
         seenNew = e.newState
       })

       toggle(box)

       fired shouldBe 1
       seenId shouldBe box.id
       seenOld shouldBe CheckState.Off
       seenNew shouldBe CheckState.On
     }
   }

   it should "report Off as the old state when unticking" in {
     startApp()
     onUi {
       val win = Window.create("CB Untoggle Test", 320, 200)
       val box = CheckBox.create("Toggle", win, checked = true)

       var seenOld: CheckState = null
       var seenNew: CheckState = null
       box.onStateChanged(e => {
         seenOld = e.oldState
         seenNew = e.newState
       })

       toggle(box)

       seenOld shouldBe CheckState.On
       seenNew shouldBe CheckState.Off
     }
   }

   it should "chain old states across successive toggles" in {
     startApp()
     onUi {
       val win = Window.create("CB Chain Test", 320, 200)
       val box = CheckBox.create("Chain", win)

       val pairs = scala.collection.mutable.ArrayBuffer.empty[(CheckState, CheckState)]
       box.onStateChanged(e => pairs += ((e.oldState, e.newState)))

       toggle(box)
       toggle(box)
       toggle(box)

       pairs.toList shouldBe List(
         (CheckState.Off, CheckState.On),
         (CheckState.On, CheckState.Off),
         (CheckState.Off, CheckState.On)
       )
     }
   }

   it should "leave the box's own state in step with the events it fires" in {
     startApp()
     onUi {
       val win = Window.create("CB In Step", 320, 200)
       val box = CheckBox.create("In step", win)

       // The state observed inside the handler must match the reported event,
       // otherwise a handler that reads `box.state` would see a stale value.
       var stateInHandler: CheckState = null
       box.onStateChanged(e => stateInHandler = box.state)

       toggle(box)
       stateInHandler shouldBe CheckState.On
       stateInHandler shouldBe box.state
     }
   }

   it should "notify every registered listener exactly once" in {
     startApp()
     onUi {
       val win = Window.create("CB Multi Listener", 320, 200)
       val box = CheckBox.create("Multi", win)

       val first = new AtomicInteger(0)
       val second = new AtomicInteger(0)
       box.onStateChanged(_ => first.incrementAndGet())
       box.onStateChanged(_ => second.incrementAndGet())

       toggle(box)

       first.get() shouldBe 1
       second.get() shouldBe 1
     }
   }

   it should "stop notifying a listener that has been removed" in {
     startApp()
     onUi {
       val win = Window.create("CB Off Test", 320, 200)
       val box = CheckBox.create("Off", win)

       val kept = new AtomicInteger(0)
       val removed = new AtomicInteger(0)
       val keptSub = box.onStateChanged(_ => kept.incrementAndGet())
       val removedSub = box.onStateChanged(_ => removed.incrementAndGet())

       box.offStateChanged(removedSub)

       toggle(box)

       kept.get() shouldBe 1
       removed.get() shouldBe 0

       box.offStateChanged(keptSub)
       toggle(box)

       kept.get() shouldBe 1
     }
   }

   it should "not fire events for a different check box" in {
     startApp()
     onUi {
       val win = Window.create("CB Isolation Test", 320, 200)
       val a = CheckBox.create("A", win)
       val b = CheckBox.create("B", win)

       val hits = new AtomicInteger(0)
       a.onStateChanged(_ => hits.incrementAndGet())

       toggle(b)
       hits.get() shouldBe 0

       toggle(a)
       hits.get() shouldBe 1
     }
   }

   it should "not fire an event when the state is set programmatically" in {
     startApp()
     onUi {
       val win = Window.create("CB Silent Set", 320, 200)
       val box = CheckBox.create("Silent", win)

       val hits = new AtomicInteger(0)
       box.onStateChanged(_ => hits.incrementAndGet())

       // Setting `state` from Scala is not a user action and must stay silent.
       box.state = CheckState.On
       hits.get() shouldBe 0
     }
   }

   it should "coexist with a button, label and text field in one window" in {
     startApp()
     onUi {
       val win = Window.create("CB Mixed Widgets", 320, 260)
       val box = CheckBox.create("Show details", win, Rectangle(20, 180, 200, 24))
       val label = Label.create("hidden", win, Rectangle(20, 150, 200, 24))
       val field = TextField.create("", win, Rectangle(20, 110, 200, 28))
       val button = Button.create("Click", win, Rectangle(20, 60, 140, 40))

       box.onStateChanged(e => label.text = if (e.newState.isTicked) "shown" else "hidden")
       field.onTextChanged(e => label.text = e.newValue)
       button.onAction(_ => ())

       toggle(box)
       label.text shouldBe "shown"
       box.isChecked shouldBe true
     }
   }
}