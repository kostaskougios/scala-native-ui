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
 * Verifies the JNI-backed collapsible / disclosure section against a real
 * AppKit view: creation (a fresh section is expanded), the enabled/
 * visibility/bounds round-trips, the title round-trip, the expanded-state
 * round-trip, the children bookkeeping (a child added to a collapsed section
 * starts hidden, and removing a stranger changes nothing), and the toggle
 * event carrying both old and new states.
 *
 * A section reports through the check box's toggle dispatch, so the suite also
 * pins that the two keep their events separate. Written against the OS-neutral
 * `osui.ui` API, and pinned onto one dedicated UI thread because AppKit is not
 * thread-safe; throwables are rethrown on the test thread so failures are never
 * silently swallowed.
 */
class SectionSpec extends AnyFlatSpec with Matchers:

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

  "Section" should "create a native section inside a window, expanded" in:
    startApp()
    onUi:
      val win = Window.create("Section Test", 320, 240)
      val section = Section.create("Details", win)
      section.id should not be 0L
      // A fresh section is an empty, expanded container.
      section.children shouldBe empty
      section.isExpanded shouldBe true

  it should "create a collapsed section when asked" in:
    startApp()
    onUi:
      val win = Window.create("Section Collapsed Test", 320, 240)
      val section = Section.create("Advanced", win, expanded = false)
      section.isExpanded shouldBe false

  it should "round-trip its title through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Section Title Test", 320, 240)
      val section = Section.create("Details", win)
      section.text shouldBe "Details"
      section.text = "Advanced"
      section.text shouldBe "Advanced"

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Section Enabled Test", 320, 240)
      val section = Section.create("Details", win)
      section.isEnabled shouldBe true
      section.setEnabled(false)
      section.isEnabled shouldBe false
      section.setEnabled(true)
      section.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Section Visible Test", 320, 240)
      val section = Section.create("Details", win)
      section.isVisible shouldBe true
      section.setVisible(false)
      section.isVisible shouldBe false
      section.setVisible(true)
      section.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Section Bounds Test", 320, 240)
      val section = Section.create("Details", win, Rectangle(30, 40, 200, 120))

      val b = section.bounds
      b.x shouldBe 30
      b.y shouldBe 40
      b.width shouldBe 200
      b.height shouldBe 120

      section.setBounds(Rectangle(50, 60, 220, 140))
      val moved = section.bounds
      moved.x shouldBe 50
      moved.y shouldBe 60
      moved.width shouldBe 220
      moved.height shouldBe 140

  it should "round-trip its expanded state" in:
    startApp()
    onUi:
      val win = Window.create("Section Expanded Test", 320, 240)
      val section = Section.create("Details", win)

      section.setExpanded(false)
      section.isExpanded shouldBe false

      section.setExpanded(true)
      section.isExpanded shouldBe true

  it should "hide its children when collapsed and show them when expanded" in:
    startApp()
    onUi:
      val win = Window.create("Section ChildrenVisible Test", 320, 240)
      val section = Section.create("Details", win, Rectangle(20, 20, 280, 160))
      val child = Label.create("content", win)

      section.add(child)
      child.isVisible shouldBe true

      section.setExpanded(false)
      child.isVisible shouldBe false

      section.setExpanded(true)
      child.isVisible shouldBe true

  it should "track the children added to and removed from it" in:
    startApp()
    onUi:
      val win = Window.create("Section Children Test", 320, 240)
      val section = Section.create("Details", win)
      val a = Button.create("A", win)
      val b = Label.create("hi", win)

      section.children shouldBe empty

      section.add(a)
      section.add(b)
      section.children should contain theSameElementsInOrderAs Seq(a, b)

      section.remove(a)
      section.children should contain theSameElementsInOrderAs Seq(b)

      section.remove(b)
      section.children shouldBe empty

  it should "start a child added to a collapsed section hidden" in:
    startApp()
    onUi:
      val win = Window.create("Section AddCollapsed Test", 320, 240)
      val section = Section.create("Details", win, expanded = false)
      val child = Label.create("content", win)

      section.add(child)
      section.children should contain theSameElementsInOrderAs Seq(child)
      child.isVisible shouldBe false

  it should "ignore removing a component that is not a child" in:
    startApp()
    onUi:
      val win = Window.create("Section Stranger Test", 320, 240)
      val section = Section.create("Details", win)
      val child = Label.create("content", win)
      val stranger = Button.create("X", win)

      section.add(child)
      section.remove(stranger)
      section.children should contain theSameElementsInOrderAs Seq(child)

  it should "fire a toggle event carrying the old and new states" in:
    startApp()
    onUi:
      val win = Window.create("Section Toggle Test", 320, 240)
      val section = Section.create("Details", win)

      var fired = 0
      var seenId = -1L
      var seenOld: CheckState = null
      var seenNew: CheckState = null
      section.onStateChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldState
        seenNew = e.newState

      // A fresh section is expanded; the first click collapses it.
      Ui.simulateSectionToggle(section)

      fired shouldBe 1
      seenId shouldBe section.id
      seenOld shouldBe CheckState.On
      seenNew shouldBe CheckState.Off

  it should "chain old states across successive toggles" in:
    startApp()
    onUi:
      val win = Window.create("Section Chain Test", 320, 240)
      val section = Section.create("Details", win)

      val pairs = scala.collection.mutable.ArrayBuffer.empty[(CheckState, CheckState)]
      section.onStateChanged(e => pairs += ((e.oldState, e.newState)))

      Ui.simulateSectionToggle(section)
      Ui.simulateSectionToggle(section)
      Ui.simulateSectionToggle(section)

      pairs.toList shouldBe List(
        (CheckState.On, CheckState.Off),
        (CheckState.Off, CheckState.On),
        (CheckState.On, CheckState.Off)
      )

  it should "leave the section's own expanded state in step with the events" in:
    startApp()
    onUi:
      val win = Window.create("Section InStep Test", 320, 240)
      val section = Section.create("Details", win)

      // The state observed inside the handler must match the reported event,
      // otherwise a handler that reads `section.isExpanded` would see a stale
      // value.
      var expandedInHandler = true
      section.onStateChanged(_ => expandedInHandler = section.isExpanded)

      Ui.simulateSectionToggle(section)
      expandedInHandler shouldBe false
      expandedInHandler shouldBe section.isExpanded

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Section MultiListener", 320, 240)
      val section = Section.create("Details", win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      section.onStateChanged(_ => first.incrementAndGet())
      section.onStateChanged(_ => second.incrementAndGet())

      Ui.simulateSectionToggle(section)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Section Off Test", 320, 240)
      val section = Section.create("Details", win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = section.onStateChanged(_ => kept.incrementAndGet())
      val removedSub = section.onStateChanged(_ => removed.incrementAndGet())

      section.offStateChanged(removedSub)

      Ui.simulateSectionToggle(section)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      section.offStateChanged(keptSub)
      Ui.simulateSectionToggle(section)

      kept.get() shouldBe 1

  it should "not fire events for a different section" in:
    startApp()
    onUi:
      val win = Window.create("Section Isolation Test", 320, 240)
      val a = Section.create("A", win, Rectangle(20, 180, 200, 60))
      val b = Section.create("B", win, Rectangle(20, 100, 200, 60))

      val hits = new AtomicInteger(0)
      a.onStateChanged(_ => hits.incrementAndGet())

      Ui.simulateSectionToggle(b)
      hits.get() shouldBe 0

      Ui.simulateSectionToggle(a)
      hits.get() shouldBe 1

  it should "not fire an event when the state is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Section SilentSet Test", 320, 240)
      val section = Section.create("Details", win)

      val hits = new AtomicInteger(0)
      section.onStateChanged(_ => hits.incrementAndGet())

      // Setting `isExpanded` from Scala is not a user action and must stay
      // silent.
      section.setExpanded(false)
      hits.get() shouldBe 0

      // The silent write still keeps the remembered state in step, so the next
      // real click reports the state the section actually held.
      Ui.simulateSectionToggle(section)
      hits.get() shouldBe 1

  it should "not share events with a check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Section CheckIsolation Test", 320, 300)
      val section = Section.create("Details", win, Rectangle(20, 240, 280, 60))
      val box = CheckBox.create("check", win, Rectangle(20, 200, 200, 24))

      val sectionHits = new AtomicInteger(0)
      val checkHits = new AtomicInteger(0)
      section.onStateChanged(_ => sectionHits.incrementAndGet())
      box.onStateChanged(_ => checkHits.incrementAndGet())

      // Both widgets share the toggle dispatch but must keep their events
      // separate, keyed by their own native handles.
      Ui.simulateSectionToggle(section)
      sectionHits.get() shouldBe 1
      checkHits.get() shouldBe 0

      Ui.simulateToggle(box)
      sectionHits.get() shouldBe 1
      checkHits.get() shouldBe 1

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Section MixedWidgets", 320, 360)
      val section = Section.create("Details", win, Rectangle(20, 280, 280, 60))
      val button = Button.create("Go", win, Rectangle(20, 240, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 200, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 160, 200, 24))

      section.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L

      // The section is a sibling of the other widgets in the window.
      section.children shouldBe empty