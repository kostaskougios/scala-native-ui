package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed grid layout container against a real AppKit view:
 * creation, the enabled/visibility round-trip, bounds, the columns and spacing
 * round-trips, the children bookkeeping, and the layout contract (children are
 * arranged in a fixed number of uniform columns, and the layout is re-run when
 * the container is resized or its columns / spacing change).
 *
 * A grid fires no events of its own, so there is no event path to exercise;
 * the suite still runs against the OS-neutral `osui.ui` API and is pinned onto
 * one dedicated UI thread because AppKit is not thread-safe. Throwables are
 * rethrown on the test thread so failures are never silently swallowed.
 */
class GridSpec extends AnyFlatSpec with Matchers:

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

  "Grid" should "create a native grid inside a window" in:
    startApp()
    onUi:
      val win = Window.create("Grid Test", 320, 240)
      val grid = Grid.create(win)
      grid.id should not be 0L
      // A fresh grid is an empty container with a single column.
      grid.children shouldBe empty
      grid.columns shouldBe 1

  it should "round-trip its enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Grid Enabled Test", 320, 240)
      val grid = Grid.create(win)
      grid.isEnabled shouldBe true
      grid.setEnabled(false)
      grid.isEnabled shouldBe false
      grid.setEnabled(true)
      grid.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Grid Visible Test", 320, 240)
      val grid = Grid.create(win)
      grid.isVisible shouldBe true
      grid.setVisible(false)
      grid.isVisible shouldBe false
      grid.setVisible(true)
      grid.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Grid Bounds Test", 320, 240)
      val grid = Grid.create(win, Rectangle(30, 40, 200, 120))

      val b = grid.bounds
      b.x shouldBe 30
      b.y shouldBe 40
      b.width shouldBe 200
      b.height shouldBe 120

      grid.setBounds(Rectangle(50, 60, 220, 140))
      val moved = grid.bounds
      moved.x shouldBe 50
      moved.y shouldBe 60
      moved.width shouldBe 220
      moved.height shouldBe 140

  it should "round-trip its column count" in:
    startApp()
    onUi:
      val win = Window.create("Grid Columns Test", 320, 240)
      val grid = Grid.create(win)
      grid.columns = 3
      grid.columns shouldBe 3
      grid.columns = 5
      grid.columns shouldBe 5

  it should "clamp a column count below 1 to 1" in:
    startApp()
    onUi:
      val win = Window.create("Grid Clamp Test", 320, 240)
      val grid = Grid.create(win)
      grid.columns = 3
      grid.columns shouldBe 3
      // A grid with no columns has nowhere to put a child: clamp to 1.
      grid.columns = 0
      grid.columns shouldBe 1
      grid.columns = -5
      grid.columns shouldBe 1

  it should "round-trip its spacing" in:
    startApp()
    onUi:
      val win = Window.create("Grid Spacing Test", 320, 240)
      val grid = Grid.create(win)
      grid.spacing shouldBe 0
      grid.spacing = 12
      grid.spacing shouldBe 12
      grid.spacing = 0
      grid.spacing shouldBe 0

  it should "track the children added to and removed from it" in:
    startApp()
    onUi:
      val win = Window.create("Grid Children Test", 320, 240)
      val grid = Grid.create(win)
      val a = Button.create("A", win)
      val b = Label.create("hi", win)

      grid.children shouldBe empty

      grid.add(a)
      grid.add(b)
      grid.children should contain theSameElementsInOrderAs Seq(a, b)

      grid.remove(a)
      grid.children should contain theSameElementsInOrderAs Seq(b)

      grid.remove(b)
      grid.children shouldBe empty

  it should "arrange its children in a fixed number of columns" in:
    startApp()
    onUi:
      val win = Window.create("Grid Arrange Test", 480, 320)
      // A 3-column grid with an 8-point gap; six 100x40 children. The cells are
      // uniform (100x40), spaced 108 apart horizontally and 48 vertically.
      val grid = Grid.create(win, Rectangle(20, 20, 340, 200))
      grid.columns = 3
      grid.spacing = 8
      val kids = (1 to 6).map(i => Button.create(s"B$i", grid, Rectangle(0, 0, 100, 40)))
      kids.foreach(grid.add)

      // First row (row 0): top-aligned at y = 200 - 40 = 160.
      kids(0).bounds shouldBe Rectangle(0, 160, 100, 40)
      kids(1).bounds shouldBe Rectangle(108, 160, 100, 40)
      kids(2).bounds shouldBe Rectangle(216, 160, 100, 40)
      // Second row (row 1): the row top drops by (40 + 8), so y = 112.
      kids(3).bounds shouldBe Rectangle(0, 112, 100, 40)
      kids(4).bounds shouldBe Rectangle(108, 112, 100, 40)
      kids(5).bounds shouldBe Rectangle(216, 112, 100, 40)

  it should "re-lay out its children when its column count changes" in:
    startApp()
    onUi:
      val win = Window.create("Grid Recolumn Test", 480, 320)
      val grid = Grid.create(win, Rectangle(20, 20, 460, 200))
      grid.columns = 2
      grid.spacing = 8
      val kids = (1 to 4).map(i => Button.create(s"B$i", grid, Rectangle(0, 0, 100, 40)))
      kids.foreach(grid.add)
      // With 2 columns the fourth child sits on the second row, column 1.
      kids(3).bounds shouldBe Rectangle(108, 112, 100, 40)

      // With 4 columns all four fit on the first row.
      grid.columns = 4
      kids(3).bounds shouldBe Rectangle(324, 160, 100, 40)

  it should "re-lay out its children when its spacing changes" in:
    startApp()
    onUi:
      val win = Window.create("Grid Respace Test", 480, 320)
      val grid = Grid.create(win, Rectangle(20, 20, 340, 200))
      grid.columns = 3
      val kids = (1 to 4).map(i => Button.create(s"B$i", grid, Rectangle(0, 0, 100, 40)))
      kids.foreach(grid.add)
      // With no gap the second row sits directly beneath the first.
      kids(3).bounds shouldBe Rectangle(0, 120, 100, 40)

      // An 8-point gap pushes the second row down by 8.
      grid.spacing = 8
      kids(3).bounds shouldBe Rectangle(0, 112, 100, 40)

  it should "carry no label of its own" in:
    startApp()
    onUi:
      val win = Window.create("Grid Text Test", 320, 240)
      val grid = Grid.create(win)
      // A grid has no label; writing one is a no-op.
      grid.text shouldBe ""
      grid.text = "ignored"
      grid.text shouldBe ""

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Grid MixedWidgets Test", 320, 360)
      val grid = Grid.create(win, Rectangle(20, 200, 280, 140))
      val button = Button.create("Go", win, Rectangle(20, 160, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 120, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 80, 200, 24))

      grid.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L

      // The grid is a sibling of the other widgets in the window.
      grid.children shouldBe empty