package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle
import osui.common.SplitOrientation

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed split pane against a real AppKit `NSSplitView`:
 * creation (both orientations), the enabled/visibility round-trip, bounds, the
 * children bookkeeping, the divider-position contract (a round-trip between
 * two panes, clamping of a position the panes cannot honour, and the no-divider
 * case — the position reads as `0` and writes are ignored when the split pane
 * holds fewer than two panes), and the label-less convention.
 *
 * A split pane fires no events of its own, so there is no event path to
 * exercise; the suite still runs against the OS-neutral `osui.ui` API and is
 * pinned onto one dedicated UI thread because AppKit is not thread-safe.
 * Throwables are rethrown on the test thread so failures are never silently
 * swallowed.
 */
class SplitPaneSpec extends AnyFlatSpec with Matchers:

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

  "SplitPane" should "create a native split pane inside a window" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane Test", 320, 240)
      val horizontal = SplitPane.create(win)
      horizontal.id should not be 0L
      // A fresh split pane is an empty container with no divider.
      horizontal.children shouldBe empty
      horizontal.orientation shouldBe SplitOrientation.Horizontal
      horizontal.dividerPosition shouldBe 0

      val vertical = SplitPane.create(win, Rectangle(20, 20, 200, 120), SplitOrientation.Vertical)
      vertical.orientation shouldBe SplitOrientation.Vertical
      vertical.children shouldBe empty
      vertical.dividerPosition shouldBe 0

  it should "round-trip its enabled state" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane Enabled Test", 320, 240)
      val split = SplitPane.create(win)
      split.isEnabled shouldBe true
      split.setEnabled(false)
      split.isEnabled shouldBe false
      split.setEnabled(true)
      split.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane Visible Test", 320, 240)
      val split = SplitPane.create(win)
      split.isVisible shouldBe true
      split.setVisible(false)
      split.isVisible shouldBe false
      split.setVisible(true)
      split.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane Bounds Test", 320, 240)
      val split = SplitPane.create(win, Rectangle(30, 40, 200, 120))

      val b = split.bounds
      b.x shouldBe 30
      b.y shouldBe 40
      b.width shouldBe 200
      b.height shouldBe 120

      split.setBounds(Rectangle(50, 60, 220, 140))
      val moved = split.bounds
      moved.x shouldBe 50
      moved.y shouldBe 60
      moved.width shouldBe 220
      moved.height shouldBe 140

  it should "track the children added to and removed from it" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane Children Test", 320, 240)
      val split = SplitPane.create(win, Rectangle(20, 20, 280, 200))
      val a = Panel.create(split, Rectangle(0, 0, 140, 200))
      val b = Panel.create(split, Rectangle(140, 0, 140, 200))

      split.children shouldBe empty

      split.add(a)
      split.add(b)
      split.children should contain theSameElementsInOrderAs Seq(a, b)

      split.remove(a)
      split.children should contain theSameElementsInOrderAs Seq(b)

      split.remove(b)
      split.children shouldBe empty

  it should "round-trip the divider position between its panes" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane Divider Test", 320, 240)
      val split = SplitPane.create(win, Rectangle(20, 20, 300, 200))
      val left = Panel.create(split, Rectangle(0, 0, 150, 200))
      val right = Panel.create(split, Rectangle(150, 0, 150, 200))
      split.add(left)
      split.add(right)

      // A position both panes can honour round-trips exactly.
      split.dividerPosition = 150
      split.dividerPosition shouldBe 150

      split.dividerPosition = 90
      split.dividerPosition shouldBe 90

  it should "clamp a divider position the panes cannot honour" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane Clamp Test", 320, 240)
      val split = SplitPane.create(win, Rectangle(20, 20, 300, 200))
      val left = Panel.create(split, Rectangle(0, 0, 150, 200))
      val right = Panel.create(split, Rectangle(150, 0, 150, 200))
      split.add(left)
      split.add(right)

      // A negative position is dragged to the minimum: the leading pane keeps
      // nothing, exactly as dragging the divider off the edge would be.
      split.dividerPosition = -50
      split.dividerPosition shouldBe 0

      // A position past the far pane is dragged to the maximum — the width the
      // panes and the divider between them allow, which is inside the split
      // pane but short of the requested value (probe-verified).
      split.dividerPosition = 9999
      val clamped = split.dividerPosition
      clamped should be > 0
      clamped should be < 300

  it should "ignore the divider position when it holds fewer than two panes" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane NoDivider Test", 320, 240)
      val split = SplitPane.create(win, Rectangle(20, 20, 300, 200))
      val only = Panel.create(split, Rectangle(0, 0, 300, 200))
      split.add(only)

      // One pane: there is no divider, so the position reads as 0 and writing
      // it is ignored.
      split.dividerPosition shouldBe 0
      split.dividerPosition = 80
      split.dividerPosition shouldBe 0

  it should "lay the panes out after the divider position moves" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane Geometry Test", 320, 240)
      val split = SplitPane.create(win, Rectangle(20, 20, 300, 200))
      val left = Panel.create(split, Rectangle(0, 0, 150, 200))
      val right = Panel.create(split, Rectangle(150, 0, 150, 200))
      split.add(left)
      split.add(right)

      // The native layout follows the divider: the leading pane's leading edge
      // matches the divider position (measured in the split pane's own
      // coordinate system, which is flipped — probe-verified).
      val pos = 120
      split.dividerPosition = pos
      val lb = left.bounds
      val rb = right.bounds
      lb.width shouldBe pos
      lb.height shouldBe 200
      // The trailing pane sits past the divider and its thickness; the panes
      // plus the divider fill the split pane.
      rb.width + (rb.x - lb.width) shouldBe 300 - pos
      rb.height shouldBe 200

  it should "keep its divider position when the split pane resizes" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane Resize Test", 420, 320)
      val split = SplitPane.create(win, Rectangle(20, 20, 300, 200))
      val left = Panel.create(split, Rectangle(0, 0, 150, 200))
      val right = Panel.create(split, Rectangle(150, 0, 150, 200))
      split.add(left)
      split.add(right)
      split.dividerPosition = 120

      split.setBounds(Rectangle(20, 20, 400, 280))

      split.dividerPosition shouldBe 120
      left.bounds.width shouldBe 120
      left.bounds.height shouldBe 280
      right.bounds.height shouldBe 280
      right.bounds.width + (right.bounds.x - left.bounds.width) shouldBe 280

      val vertical = SplitPane.create(win, Rectangle(20, 20, 300, 200), SplitOrientation.Vertical)
      val top = Panel.create(vertical, Rectangle(0, 0, 300, 80))
      val bottom = Panel.create(vertical, Rectangle(0, 80, 300, 120))
      vertical.add(top)
      vertical.add(bottom)
      vertical.dividerPosition = 80

      vertical.setBounds(Rectangle(20, 20, 300, 280))

      vertical.dividerPosition shouldBe 80
      top.bounds.height shouldBe 80
      bottom.bounds.height + (bottom.bounds.y - top.bounds.height) shouldBe 200

  it should "carry no label of its own" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane Text Test", 320, 240)
      val split = SplitPane.create(win)
      // A split pane has no label; writing one is a no-op.
      split.text shouldBe ""
      split.text = "ignored"
      split.text shouldBe ""

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("SplitPane MixedWidgets Test", 320, 360)
      val split = SplitPane.create(win, Rectangle(20, 200, 280, 140))
      val button = Button.create("Go", win, Rectangle(20, 160, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 120, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 80, 200, 24))

      split.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L

      // The split pane is a sibling of the other widgets in the window.
      split.children shouldBe empty