package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.CheckState
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed switch button against a real AppKit `NSSwitch`:
 * the on/off state (including the mixed-write settlement), the bare-switch
 * text contract, enabled/visibility, bounds, and the toggle event carrying
 * both old and new states.
 *
 * A switch button is a check box in all but appearance, so the suite also
 * pins the two differences: `text` is always the empty string, and there is
 * no true mixed state. Written against the OS-neutral `osui.ui` API, and
 * pinned onto one dedicated UI thread because AppKit is not thread-safe;
 * throwables are rethrown on the test thread so failures are never silently
 * swallowed.
 */
class SwitchButtonSpec extends AnyFlatSpec with Matchers:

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

  "SwitchButton" should "create a native switch button, untoggled" in:
    startApp()
    onUi:
      val win = Window.create("Switch Test", 320, 200)
      val sw = SwitchButton.create(win)
      sw.id should not be 0L
      sw.state shouldBe CheckState.Off
      sw.isChecked shouldBe false

  it should "create an on switch button when asked" in:
    startApp()
    onUi:
      val win = Window.create("Switch On Test", 320, 200)
      val sw = SwitchButton.create(win, on = true)
      sw.state shouldBe CheckState.On
      sw.isChecked shouldBe true

  it should "carry no title: text is always empty and writing does nothing" in:
    startApp()
    onUi:
      val win = Window.create("Switch Text Test", 320, 200)
      val sw = SwitchButton.create(win, on = true)
      sw.text shouldBe ""
      sw.text = "should be ignored"
      sw.text shouldBe ""
      // The state is untouched by the ignored write.
      sw.state shouldBe CheckState.On

  it should "round-trip the on/off states through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Switch State Test", 320, 200)
      val sw = SwitchButton.create(win)

      sw.state = CheckState.On
      sw.state shouldBe CheckState.On

      sw.state = CheckState.Off
      sw.state shouldBe CheckState.Off

  it should "settle a mixed write as on: there is no true mixed state" in:
    startApp()
    onUi:
      val win = Window.create("Switch Mixed Test", 320, 200)
      val sw = SwitchButton.create(win)
      sw.supportsMixedState shouldBe false

      // A switch has no true mixed state: a Mixed write settles as On — the
      // ticked side — rather than being kept.
      sw.state = CheckState.Mixed
      sw.state shouldBe CheckState.On

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Switch Enabled Test", 320, 200)
      val sw = SwitchButton.create(win)
      sw.isEnabled shouldBe true
      sw.setEnabled(false)
      sw.isEnabled shouldBe false
      sw.setEnabled(true)
      sw.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Switch Visible Test", 320, 200)
      val sw = SwitchButton.create(win)
      sw.isVisible shouldBe true
      sw.setVisible(false)
      sw.isVisible shouldBe false
      sw.setVisible(true)
      sw.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Switch Bounds Test", 320, 200)
      val sw = SwitchButton.create(win, Rectangle(10, 20, 44, 24))

      val b = sw.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 44
      b.height shouldBe 24

      sw.setBounds(Rectangle(30, 40, 48, 28))
      val moved = sw.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 48
      moved.height shouldBe 28

  it should "fire a toggle event carrying the old and new states" in:
    startApp()
    onUi:
      val win = Window.create("Switch Toggle Test", 320, 200)
      val sw = SwitchButton.create(win)

      var fired = 0
      var seenId = -1L
      var seenOld: CheckState = null
      var seenNew: CheckState = null
      sw.onStateChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldState
        seenNew = e.newState

      Ui.simulateSwitchButtonToggle(sw)

      fired shouldBe 1
      seenId shouldBe sw.id
      seenOld shouldBe CheckState.Off
      seenNew shouldBe CheckState.On

  it should "report On as the old state when toggling off" in:
    startApp()
    onUi:
      val win = Window.create("Switch Untoggle Test", 320, 200)
      val sw = SwitchButton.create(win, on = true)

      var seenOld: CheckState = null
      var seenNew: CheckState = null
      sw.onStateChanged: e =>
        seenOld = e.oldState
        seenNew = e.newState

      Ui.simulateSwitchButtonToggle(sw)

      seenOld shouldBe CheckState.On
      seenNew shouldBe CheckState.Off

  it should "chain old states across successive toggles" in:
    startApp()
    onUi:
      val win = Window.create("Switch Chain Test", 320, 200)
      val sw = SwitchButton.create(win)

      val pairs = scala.collection.mutable.ArrayBuffer.empty[(CheckState, CheckState)]
      sw.onStateChanged(e => pairs += ((e.oldState, e.newState)))

      Ui.simulateSwitchButtonToggle(sw)
      Ui.simulateSwitchButtonToggle(sw)
      Ui.simulateSwitchButtonToggle(sw)

      pairs.toList shouldBe List(
        (CheckState.Off, CheckState.On),
        (CheckState.On, CheckState.Off),
        (CheckState.Off, CheckState.On)
      )

  it should "leave the switch's own state in step with the events it fires" in:
    startApp()
    onUi:
      val win = Window.create("Switch In Step", 320, 200)
      val sw = SwitchButton.create(win)

      // The state observed inside the handler must match the reported event,
      // otherwise a handler that reads `sw.state` would see a stale value.
      var stateInHandler: CheckState = null
      sw.onStateChanged(e => stateInHandler = sw.state)

      Ui.simulateSwitchButtonToggle(sw)
      stateInHandler shouldBe CheckState.On
      stateInHandler shouldBe sw.state

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Switch MultiListener", 320, 200)
      val sw = SwitchButton.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      sw.onStateChanged(_ => first.incrementAndGet())
      sw.onStateChanged(_ => second.incrementAndGet())

      Ui.simulateSwitchButtonToggle(sw)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Switch Off Test", 320, 200)
      val sw = SwitchButton.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = sw.onStateChanged(_ => kept.incrementAndGet())
      val removedSub = sw.onStateChanged(_ => removed.incrementAndGet())

      sw.offStateChanged(removedSub)

      Ui.simulateSwitchButtonToggle(sw)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      sw.offStateChanged(keptSub)
      Ui.simulateSwitchButtonToggle(sw)

      kept.get() shouldBe 1

  it should "not fire events for a different switch button" in:
    startApp()
    onUi:
      val win = Window.create("Switch Isolation Test", 320, 200)
      val a = SwitchButton.create(win, Rectangle(20, 140, 44, 24))
      val b = SwitchButton.create(win, Rectangle(20, 100, 44, 24))

      val hits = new AtomicInteger(0)
      a.onStateChanged(_ => hits.incrementAndGet())

      Ui.simulateSwitchButtonToggle(b)
      hits.get() shouldBe 0

      Ui.simulateSwitchButtonToggle(a)
      hits.get() shouldBe 1

  it should "not fire an event when the state is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Switch Silent Set", 320, 200)
      val sw = SwitchButton.create(win)

      val hits = new AtomicInteger(0)
      sw.onStateChanged(_ => hits.incrementAndGet())

      // Setting `state` from Scala is not a user action and must stay silent.
      sw.state = CheckState.On
      hits.get() shouldBe 0

      // The silent write still keeps the remembered state in step, so the
      // next real toggle reports the state the switch actually held.
      Ui.simulateSwitchButtonToggle(sw)
      hits.get() shouldBe 1

  it should "not share events with a check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Switch CheckIsolation Test", 320, 260)
      val sw = SwitchButton.create(win, Rectangle(20, 200, 44, 24))
      val box = CheckBox.create("check", win, Rectangle(20, 160, 200, 24))

      val switchHits = new AtomicInteger(0)
      val checkHits = new AtomicInteger(0)
      sw.onStateChanged(_ => switchHits.incrementAndGet())
      box.onStateChanged(_ => checkHits.incrementAndGet())

      // Both widgets share the toggle dispatch but must keep their events
      // separate, keyed by their own native handles.
      Ui.simulateSwitchButtonToggle(sw)
      switchHits.get() shouldBe 1
      checkHits.get() shouldBe 0

      Ui.simulateToggle(box)
      switchHits.get() shouldBe 1
      checkHits.get() shouldBe 1

  it should "coexist with a check box, label and button in one window" in:
    startApp()
    onUi:
      val win = Window.create("Switch MixedWidgets", 320, 300)
      val sw = SwitchButton.create(win, Rectangle(20, 240, 44, 24))
      val label = Label.create("off", win, Rectangle(20, 200, 200, 24))
      val box = CheckBox.create("show details", win, Rectangle(20, 160, 200, 24))
      val button = Button.create("Click", win, Rectangle(20, 100, 140, 40))

      sw.onStateChanged(e => label.text = if (e.newState.isTicked) "on" else "off")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateSwitchButtonToggle(sw)
      label.text shouldBe "on"
      sw.isChecked shouldBe true