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
 * Verifies the JNI-backed radio button and its group against real AppKit
 * `NSButton`s in radio mode: title, selection, exclusivity (single button
 * and between groups), enabled/visibility, bounds, the toggle event carrying
 * old and new states, and the group's selection events.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class RadioButtonSpec extends AnyFlatSpec with Matchers:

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

  "RadioButton" should "create a native radio button with the given title, unselected" in:
    startApp()
    onUi:
      val win = Window.create("Radio Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("Fast", group)
      radio.text shouldBe "Fast"
      radio.id should not be 0L
      radio.isSelected shouldBe false

  it should "create a selected radio button when asked" in:
    startApp()
    onUi:
      val win = Window.create("Radio Selected Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("Fast", group, selected = true)
      radio.isSelected shouldBe true

  it should "update and read back its title" in:
    startApp()
    onUi:
      val win = Window.create("Radio Title Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("Original", group)
      radio.text = "Renamed"
      radio.text shouldBe "Renamed"

  it should "round-trip its selected state through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Radio State Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("State", group)

      radio.setSelected(true)
      radio.isSelected shouldBe true

      radio.setSelected(false)
      radio.isSelected shouldBe false

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Radio Enabled Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("Enabled", group)
      radio.isEnabled shouldBe true
      radio.setEnabled(false)
      radio.isEnabled shouldBe false
      radio.setEnabled(true)
      radio.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Radio Visible Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("Visible", group)
      radio.isVisible shouldBe true
      radio.setVisible(false)
      radio.isVisible shouldBe false
      radio.setVisible(true)
      radio.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Radio Bounds Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("Bounds", group, Rectangle(10, 20, 200, 24))

      val b = radio.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 200
      b.height shouldBe 24

      radio.setBounds(Rectangle(30, 40, 220, 28))
      val moved = radio.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 220
      moved.height shouldBe 28

  it should "select a radio button by clicking it" in:
    startApp()
    onUi:
      val win = Window.create("Radio Click Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("Click", group)

      var fired = 0
      var seenId = -1L
      var seenOld: CheckState = null
      var seenNew: CheckState = null
      radio.onStateChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldState
        seenNew = e.newState

      Ui.simulateRadioClick(radio)

      fired shouldBe 1
      seenId shouldBe radio.id
      seenOld shouldBe CheckState.Off
      seenNew shouldBe CheckState.On
      radio.isSelected shouldBe true

  it should "clear the previously selected member when another is clicked" in:
    startApp()
    onUi:
      val win = Window.create("Radio Exclusive Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val first = RadioButton.create("First", group)
      val second = RadioButton.create("Second", group)

      Ui.simulateRadioClick(first)
      first.isSelected shouldBe true

      Ui.simulateRadioClick(second)
      second.isSelected shouldBe true
      first.isSelected shouldBe false

  it should "report the selection through the group" in:
    startApp()
    onUi:
      val win = Window.create("Radio Group Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val first = RadioButton.create("First", group)
      val second = RadioButton.create("Second", group)

      group.buttons.size shouldBe 2
      group.selectedIndex shouldBe -1
      group.selected shouldBe empty

      Ui.simulateRadioClick(second)
      group.selectedIndex shouldBe 1
      group.selected shouldBe Some(second)

      Ui.simulateRadioClick(first)
      group.selectedIndex shouldBe 0
      group.selected shouldBe Some(first)

  it should "select a member programmatically and clear the others" in:
    startApp()
    onUi:
      val win = Window.create("Radio SelectIndex Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val first = RadioButton.create("First", group)
      val second = RadioButton.create("Second", group)

      Ui.simulateRadioClick(first)
      group.selectIndex(1)
      second.isSelected shouldBe true
      first.isSelected shouldBe false
      group.selectedIndex shouldBe 1

      // An out-of-range index is ignored.
      group.selectIndex(5)
      second.isSelected shouldBe true
      group.selectIndex(-1)
      second.isSelected shouldBe true

  it should "keep two groups in one window independent" in:
    startApp()
    onUi:
      val win = Window.create("Radio Groups Test", 320, 260)
      val formats = RadioButtonGroup.create(win)
      val png = RadioButton.create("PNG", formats)
      val jpeg = RadioButton.create("JPEG", formats)
      val orientation = RadioButtonGroup.create(win)
      val portrait = RadioButton.create("Portrait", orientation, selected = true)

      Ui.simulateRadioClick(png)
      png.isSelected shouldBe true
      portrait.isSelected shouldBe true

      Ui.simulateRadioClick(jpeg)
      jpeg.isSelected shouldBe true
      png.isSelected shouldBe false
      portrait.isSelected shouldBe true

      Ui.simulateRadioClick(portrait)
      portrait.isSelected shouldBe true
      jpeg.isSelected shouldBe true

  it should "fire a selection-change event when the user selects a member" in:
    startApp()
    onUi:
      val win = Window.create("Radio SelEvent Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val first = RadioButton.create("First", group)
      val second = RadioButton.create("Second", group)

      var fired = 0
      var seenId = -1L
      var seenIndex = -2
      group.onSelectionChanged: e =>
        fired += 1
        seenId = e.componentId
        seenIndex = e.selectedIndex

      Ui.simulateRadioClick(second)

      fired shouldBe 1
      seenId shouldBe group.id
      seenIndex shouldBe 1

      Ui.simulateRadioClick(first)
      fired shouldBe 2
      seenIndex shouldBe 0

  it should "not re-fire the selection event for the already-selected member" in:
    startApp()
    onUi:
      val win = Window.create("Radio Repeat Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val first = RadioButton.create("First", group)
      RadioButton.create("Second", group)

      val fired = new AtomicInteger(0)
      group.onSelectionChanged(_ => fired.incrementAndGet())

      Ui.simulateRadioClick(first)
      fired.get() shouldBe 1

      // Clicking the selected member again may still reach the toolkit's
      // action path, but the selection has not moved, so no repeat event.
      Ui.simulateRadioClick(first)
      fired.get() shouldBe 1
      first.isSelected shouldBe true

  it should "not fire events when the selection is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Radio Silent Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val first = RadioButton.create("First", group)
      val second = RadioButton.create("Second", group)

      val radioHits = new AtomicInteger(0)
      val groupHits = new AtomicInteger(0)
      first.onStateChanged(_ => radioHits.incrementAndGet())
      group.onSelectionChanged(_ => groupHits.incrementAndGet())

      // Setting `selected` from Scala is not a user action and must stay
      // silent, on both the button and the group.
      first.setSelected(true)
      radioHits.get() shouldBe 0
      groupHits.get() shouldBe 0

      group.selectIndex(1)
      radioHits.get() shouldBe 0
      groupHits.get() shouldBe 0
      second.isSelected shouldBe true

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Radio Multi Listener", 320, 200)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("Multi", group)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      radio.onStateChanged(_ => first.incrementAndGet())
      radio.onStateChanged(_ => second.incrementAndGet())

      Ui.simulateRadioClick(radio)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Radio Off Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("Off", group)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = radio.onStateChanged(_ => kept.incrementAndGet())
      val removedSub = radio.onStateChanged(_ => removed.incrementAndGet())

      radio.offStateChanged(removedSub)

      Ui.simulateRadioClick(radio)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      radio.offStateChanged(keptSub)
      Ui.simulateRadioClick(radio)

      kept.get() shouldBe 1

  it should "not fire an event for a different radio button in the same group" in:
    startApp()
    onUi:
      val win = Window.create("Radio Isolation Test", 320, 200)
      val group = RadioButtonGroup.create(win)
      val a = RadioButton.create("A", group)
      val b = RadioButton.create("B", group)

      val hits = new AtomicInteger(0)
      a.onStateChanged(_ => hits.incrementAndGet())

      Ui.simulateRadioClick(b)
      hits.get() shouldBe 0

      Ui.simulateRadioClick(a)
      hits.get() shouldBe 1

  it should "coexist with a button, check box and label in one window" in:
    startApp()
    onUi:
      val win = Window.create("Radio Mixed Widgets", 320, 300)
      val group = RadioButtonGroup.create(win)
      val radio = RadioButton.create("Pick me", group, Rectangle(20, 220, 200, 24))
      val label = Label.create("nothing", win, Rectangle(20, 190, 200, 24))
      val box = CheckBox.create("Show details", win, Rectangle(20, 150, 200, 24))
      val button = Button.create("Click", win, Rectangle(20, 100, 140, 40))

      radio.onStateChanged(e => label.text = if (e.newState.isTicked) "picked" else "unpicked")
      box.onStateChanged(e => label.text = if (e.newState.isTicked) "shown" else "hidden")
      button.onAction(_ => ())

      Ui.simulateRadioClick(radio)
      label.text shouldBe "picked"
      radio.isSelected shouldBe true