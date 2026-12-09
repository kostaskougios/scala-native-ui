package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.BorderRegion
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed border layout container against a real AppKit view:
 * creation, the enabled/visibility round-trip, bounds, the spacing round-trip,
 * the children bookkeeping, the region bookkeeping, and the layout contract
 * (children are placed into the five named regions and *sized* to them — north
 * and south span the full width at the child's own height, east and west take
 * the child's own width at the band's full height, centre fills the remainder —
 * and the layout is re-run when the container is resized or its spacing changes).
 *
 * A border fires no events of its own, so there is no event path to exercise;
 * the suite still runs against the OS-neutral `osui.ui` API and is pinned onto
 * one dedicated UI thread because AppKit is not thread-safe. Throwables are
 * rethrown on the test thread so failures are never silently swallowed.
 */
class BorderSpec extends AnyFlatSpec with Matchers:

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

  "Border" should "create a native border inside a window" in:
    startApp()
    onUi:
      val win = Window.create("Border Test", 320, 240)
      val border = Border.create(win)
      border.id should not be 0L
      // A fresh border is an empty container.
      border.children shouldBe empty

  it should "round-trip its enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Border Enabled Test", 320, 240)
      val border = Border.create(win)
      border.isEnabled shouldBe true
      border.setEnabled(false)
      border.isEnabled shouldBe false
      border.setEnabled(true)
      border.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Border Visible Test", 320, 240)
      val border = Border.create(win)
      border.isVisible shouldBe true
      border.setVisible(false)
      border.isVisible shouldBe false
      border.setVisible(true)
      border.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Border Bounds Test", 320, 240)
      val border = Border.create(win, Rectangle(30, 40, 200, 120))

      val b = border.bounds
      b.x shouldBe 30
      b.y shouldBe 40
      b.width shouldBe 200
      b.height shouldBe 120

      border.setBounds(Rectangle(50, 60, 220, 140))
      val moved = border.bounds
      moved.x shouldBe 50
      moved.y shouldBe 60
      moved.width shouldBe 220
      moved.height shouldBe 140

  it should "round-trip its spacing" in:
    startApp()
    onUi:
      val win = Window.create("Border Spacing Test", 320, 240)
      val border = Border.create(win)
      border.spacing shouldBe 0
      border.spacing = 12
      border.spacing shouldBe 12
      border.spacing = 0
      border.spacing shouldBe 0

  it should "track the children added to and removed from it" in:
    startApp()
    onUi:
      val win = Window.create("Border Children Test", 320, 240)
      val border = Border.create(win)
      val a = Button.create("A", win)
      val b = Label.create("hi", win)

      border.children shouldBe empty

      // A region holds at most one child, so the two tracked children go into
      // different regions to both survive being added.
      border.add(a, BorderRegion.North)
      border.add(b, BorderRegion.South)
      border.children should contain theSameElementsInOrderAs Seq(a, b)

      border.remove(a)
      border.children should contain theSameElementsInOrderAs Seq(b)

      border.remove(b)
      border.children shouldBe empty

  it should "place its children in the five named regions" in:
    startApp()
    onUi:
      val win = Window.create("Border Regions Test", 480, 320)
      // A 400x300 border with a 10-point gap. North is 50 tall, south 40, west
      // and east 80 wide. The band between north and south is (300 - 50 - 10) -
      // (40 + 10) = 190 tall; the centre column is (400 - 80 - 10) - (80 + 10)
      // = 220 wide.
      val border = Border.create(win, Rectangle(20, 20, 400, 300))
      border.spacing = 10
      val north = Button.create("N", border, Rectangle(0, 0, 100, 50))
      val south = Button.create("S", border, Rectangle(0, 0, 100, 40))
      val west = Button.create("W", border, Rectangle(0, 0, 80, 100))
      val east = Button.create("E", border, Rectangle(0, 0, 80, 100))
      val centre = Button.create("C", border, Rectangle(0, 0, 100, 100))

      border.add(north, BorderRegion.North)
      border.add(south, BorderRegion.South)
      border.add(west, BorderRegion.West)
      border.add(east, BorderRegion.East)
      border.add(centre, BorderRegion.Center)

      // North spans the full width at its own height, pinned to the top edge.
      north.bounds shouldBe Rectangle(0, 250, 400, 50)
      // South spans the full width at its own height, pinned to the bottom edge.
      south.bounds shouldBe Rectangle(0, 0, 400, 40)
      // West takes its own width at the band's full height, on the left.
      west.bounds shouldBe Rectangle(0, 50, 80, 190)
      // East takes its own width at the band's full height, on the right.
      east.bounds shouldBe Rectangle(320, 50, 80, 190)
      // Centre fills whatever is left over.
      centre.bounds shouldBe Rectangle(90, 50, 220, 190)

  it should "re-lay out its children when its bounds change" in:
    startApp()
    onUi:
      val win = Window.create("Border Resize Test", 480, 320)
      // A 400x300 border with a 10-point gap, a 50-tall north and a centre.
      val border = Border.create(win, Rectangle(20, 20, 400, 300))
      border.spacing = 10
      val north = Button.create("N", border, Rectangle(0, 0, 100, 50))
      val centre = Button.create("C", border, Rectangle(0, 0, 100, 100))
      border.add(north, BorderRegion.North)
      border.add(centre, BorderRegion.Center)

      // The band between north and the bottom is (300 - 50 - 10) = 240 tall.
      north.bounds shouldBe Rectangle(0, 250, 400, 50)
      centre.bounds shouldBe Rectangle(0, 0, 400, 240)

      // Shrinking the border to 200 tall shrinks the centre band with it.
      border.setBounds(Rectangle(20, 20, 400, 200))
      north.bounds shouldBe Rectangle(0, 150, 400, 50)
      centre.bounds shouldBe Rectangle(0, 0, 400, 140)

  it should "re-lay out its children when its spacing changes" in:
    startApp()
    onUi:
      val win = Window.create("Border Respace Test", 480, 320)
      // A 400x300 border with a 50-tall north, a 40-tall south and a centre.
      val border = Border.create(win, Rectangle(20, 20, 400, 300))
      val north = Button.create("N", border, Rectangle(0, 0, 100, 50))
      val south = Button.create("S", border, Rectangle(0, 0, 100, 40))
      val centre = Button.create("C", border, Rectangle(0, 0, 100, 100))
      border.add(north, BorderRegion.North)
      border.add(south, BorderRegion.South)
      border.add(centre, BorderRegion.Center)

      // With no gap the centre band runs from y = 40 to y = 250 (210 tall).
      north.bounds shouldBe Rectangle(0, 250, 400, 50)
      south.bounds shouldBe Rectangle(0, 0, 400, 40)
      centre.bounds shouldBe Rectangle(0, 40, 400, 210)

      // A 10-point gap shrinks the band from both sides (190 tall, from y = 50).
      border.spacing = 10
      north.bounds shouldBe Rectangle(0, 250, 400, 50)
      south.bounds shouldBe Rectangle(0, 0, 400, 40)
      centre.bounds shouldBe Rectangle(0, 50, 400, 190)

  it should "replace the child an occupied region already holds" in:
    startApp()
    onUi:
      val win = Window.create("Border Replace Test", 320, 240)
      val border = Border.create(win)
      val a = Button.create("A", win)
      val b = Button.create("B", win)

      border.add(a, BorderRegion.North)
      border.children should contain theSameElementsInOrderAs Seq(a)
      border.regionOf(a) shouldBe Some(BorderRegion.North)

      // Adding `b` to the same region drops `a` (the region holds at most one).
      border.add(b, BorderRegion.North)
      border.children should contain theSameElementsInOrderAs Seq(b)
      border.regionOf(b) shouldBe Some(BorderRegion.North)
      border.regionOf(a) shouldBe None

  it should "report the region of each of its children" in:
    startApp()
    onUi:
      val win = Window.create("Border RegionOf Test", 320, 240)
      val border = Border.create(win)
      val north = Button.create("N", win)
      val centre = Button.create("C", win)
      val stranger = Button.create("X", win)

      border.add(north, BorderRegion.North)
      border.add(centre, BorderRegion.Center)

      border.regionOf(north) shouldBe Some(BorderRegion.North)
      border.regionOf(centre) shouldBe Some(BorderRegion.Center)
      // A component that is not a child has no region.
      border.regionOf(stranger) shouldBe None

  it should "place a regionless add into the centre" in:
    startApp()
    onUi:
      val win = Window.create("Border DefaultRegion Test", 320, 240)
      // The default border is 220x160 (Border.DefaultBounds).
      val border = Border.create(win)
      val child = Button.create("C", win, Rectangle(0, 0, 100, 50))

      // The regionless add places the child into the centre, which fills the
      // whole (empty) border.
      border.add(child)
      border.regionOf(child) shouldBe Some(BorderRegion.Center)
      child.bounds shouldBe Rectangle(0, 0, 220, 160)

  it should "carry no label of its own" in:
    startApp()
    onUi:
      val win = Window.create("Border Text Test", 320, 240)
      val border = Border.create(win)
      // A border has no label; writing one is a no-op.
      border.text shouldBe ""
      border.text = "ignored"
      border.text shouldBe ""

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Border MixedWidgets Test", 320, 360)
      val border = Border.create(win, Rectangle(20, 200, 280, 140))
      val button = Button.create("Go", win, Rectangle(20, 160, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 120, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 80, 200, 24))

      border.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L

      // The border is a sibling of the other widgets in the window.
      border.children shouldBe empty