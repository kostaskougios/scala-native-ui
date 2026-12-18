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
 * Verifies the JNI-backed stack / card layout against a real AppKit
 * `NSStackView`: creation, the enabled/visibility round-trip, bounds, the
 * children bookkeeping, the card-adoption + selected-index contract (a fresh
 * stack shows no card, an out-of-range index is ignored, a re-pick is a no-op),
 * and the removal re-sync (removing the shown card shows nothing, removing a
 * card before the shown one shifts the index down).
 *
 * A stack fires no events of its own, so there is no event path to exercise;
 * the suite still runs against the OS-neutral `osui.ui` API and is pinned onto
 * one dedicated UI thread because AppKit is not thread-safe. Throwables are
 * rethrown on the test thread so failures are never silently swallowed.
 */
class StackSpec extends AnyFlatSpec with Matchers:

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

  "Stack" should "create a native stack inside a window" in:
    startApp()
    onUi:
      val win = Window.create("Stack Test", 320, 240)
      val stack = Stack.create(win)
      stack.id should not be 0L
      // A fresh stack is an empty container that shows no card.
      stack.children shouldBe empty
      stack.selectedIndex shouldBe -1
      stack.selected shouldBe empty

  it should "round-trip its enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Stack Enabled Test", 320, 240)
      val stack = Stack.create(win)
      stack.isEnabled shouldBe true
      stack.setEnabled(false)
      stack.isEnabled shouldBe false
      stack.setEnabled(true)
      stack.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Stack Visible Test", 320, 240)
      val stack = Stack.create(win)
      stack.isVisible shouldBe true
      stack.setVisible(false)
      stack.isVisible shouldBe false
      stack.setVisible(true)
      stack.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Stack Bounds Test", 320, 240)
      val stack = Stack.create(win, Rectangle(30, 40, 200, 120))

      val b = stack.bounds
      b.x shouldBe 30
      b.y shouldBe 40
      b.width shouldBe 200
      b.height shouldBe 120

      stack.setBounds(Rectangle(50, 60, 220, 140))
      val moved = stack.bounds
      moved.x shouldBe 50
      moved.y shouldBe 60
      moved.width shouldBe 220
      moved.height shouldBe 140

  it should "track the children added to and removed from it" in:
    startApp()
    onUi:
      val win = Window.create("Stack Children Test", 320, 240)
      val stack = Stack.create(win)
      val a = Button.create("A", win)
      val b = Label.create("hi", win)

      stack.children shouldBe empty

      stack.add(a)
      stack.add(b)
      stack.children should contain theSameElementsInOrderAs Seq(a, b)

      stack.remove(a)
      stack.children should contain theSameElementsInOrderAs Seq(b)

      stack.remove(b)
      stack.children shouldBe empty

  it should "adopt a card and show it by index" in:
    startApp()
    onUi:
      val win = Window.create("Stack Adopt Test", 320, 240)
      val stack = Stack.create(win)
      val a = Button.create("A", win, Rectangle(10, 10, 100, 40))
      val b = Button.create("B", win, Rectangle(10, 60, 100, 40))
      val c = Button.create("C", win, Rectangle(10, 110, 100, 40))

      // Adopt the cards; a freshly adopted card is hidden until shown.
      stack.add(a)
      stack.add(b)
      stack.add(c)
      stack.children should contain theSameElementsInOrderAs Seq(a, b, c)
      a.isVisible shouldBe false
      b.isVisible shouldBe false
      c.isVisible shouldBe false

      // Show the second card: only it is visible.
      stack.selectedIndex = 1
      stack.selectedIndex shouldBe 1
      stack.selected shouldBe Some(b)
      a.isVisible shouldBe false
      b.isVisible shouldBe true
      c.isVisible shouldBe false

  it should "adopt a widget whose handle is an inner view" in:
    startApp()
    onUi:
      val win = Window.create("Stack Inner Test", 320, 240)
      val stack = Stack.create(win)
      // A text area's handle is the text view, sitting inside a clip view
      // inside the scroll view that is the parent's subview: the card the
      // stack holds is that scroll view, so the selection has to name it —
      // adopting the inner view instead would leave the scroll view behind as
      // a stray subview and the shown card would be the wrong one.
      val a = TextArea.create("one", stack)
      val b = TextArea.create("two", stack)

      stack.add(a)
      stack.add(b)
      stack.selectedIndex = 1
      a.isVisible shouldBe false
      b.isVisible shouldBe true

      stack.selectedIndex = 0
      a.isVisible shouldBe true
      b.isVisible shouldBe false

      // Removing the shown card leaves no card shown, as for any card.
      stack.remove(a)
      stack.selectedIndex shouldBe -1
      b.isVisible shouldBe false

  it should "resize a widget created inside the stack when adopted as a card" in:
    startApp()
    onUi:
      val win = Window.create("Stack Resize Existing Card Test", 420, 320)
      val stack = Stack.create(win, Rectangle(20, 20, 280, 200))
      val tree = Tree.create(Nil, stack, Rectangle(0, 0, 280, 200))

      stack.add(tree)
      stack.selectedIndex = 0
      tree.bounds.width shouldBe 280
      tree.bounds.height shouldBe 200

      stack.setBounds(Rectangle(20, 20, 380, 260))

      tree.bounds.width shouldBe 380
      tree.bounds.height shouldBe 260

  it should "resize a card when it moves to a differently sized stack" in:
    startApp()
    onUi:
      val win = Window.create("Stack Reparent Resize Test", 800, 500)
      val source = Stack.create(win, Rectangle(10, 10, 280, 200))
      val target = Stack.create(win, Rectangle(310, 10, 380, 260))
      val tree = Tree.create(Nil, source, Rectangle(0, 0, 280, 200))

      source.add(tree)
      source.selectedIndex = 0
      tree.bounds.width shouldBe 280
      tree.isVisible shouldBe true

      source.remove(tree)
      target.add(tree)
      target.selectedIndex = 0

      tree.bounds.width shouldBe 380
      tree.bounds.height shouldBe 260
      tree.isVisible shouldBe true

      target.setBounds(Rectangle(310, 10, 500, 320))
      tree.bounds.width shouldBe 500
      tree.bounds.height shouldBe 320

  it should "ignore an out-of-range index" in:
    startApp()
    onUi:
      val win = Window.create("Stack OutOfRange Test", 320, 240)
      val stack = Stack.create(win)
      val a = Button.create("A", win)
      val b = Button.create("B", win)
      stack.add(a)
      stack.add(b)

      stack.selectedIndex = 0
      stack.selectedIndex shouldBe 0

      // An out-of-range index is ignored, and a shown stack cannot be
      // deselected through the API (the same contract the list box follows).
      stack.selectedIndex = 5
      stack.selectedIndex shouldBe 0
      stack.selectedIndex = -1
      stack.selectedIndex shouldBe 0

  it should "leave the selection unchanged when the shown card is re-picked" in:
    startApp()
    onUi:
      val win = Window.create("Stack RePick Test", 320, 240)
      val stack = Stack.create(win)
      val a = Button.create("A", win)
      val b = Button.create("B", win)
      stack.add(a)
      stack.add(b)

      stack.selectedIndex = 1
      stack.selectedIndex shouldBe 1

      // Re-picking the shown card is a no-op.
      stack.selectedIndex = 1
      stack.selectedIndex shouldBe 1
      stack.selected shouldBe Some(b)
      b.isVisible shouldBe true
      a.isVisible shouldBe false

  it should "show no card when the shown card is removed" in:
    startApp()
    onUi:
      val win = Window.create("Stack RemoveShown Test", 320, 240)
      val stack = Stack.create(win)
      val a = Button.create("A", win)
      val b = Button.create("B", win)
      val c = Button.create("C", win)
      stack.add(a)
      stack.add(b)
      stack.add(c)

      stack.selectedIndex = 1
      stack.selected shouldBe Some(b)

      // Removing the shown card leaves no card shown.
      stack.remove(b)
      stack.selectedIndex shouldBe -1
      stack.selected shouldBe empty
      stack.children should contain theSameElementsInOrderAs Seq(a, c)

  it should "shift the shown index when a card before it is removed" in:
    startApp()
    onUi:
      val win = Window.create("Stack Shift Test", 320, 240)
      val stack = Stack.create(win)
      val a = Button.create("A", win)
      val b = Button.create("B", win)
      val c = Button.create("C", win)
      stack.add(a)
      stack.add(b)
      stack.add(c)

      stack.selectedIndex = 2
      stack.selected shouldBe Some(c)

      // Removing a card before the shown one shifts the shown index down, and
      // the shown card stays shown.
      stack.remove(a)
      stack.selectedIndex shouldBe 1
      stack.selected shouldBe Some(c)
      c.isVisible shouldBe true
      b.isVisible shouldBe false

  it should "carry no label of its own" in:
    startApp()
    onUi:
      val win = Window.create("Stack Text Test", 320, 240)
      val stack = Stack.create(win)
      // A stack has no label; writing one is a no-op.
      stack.text shouldBe ""
      stack.text = "ignored"
      stack.text shouldBe ""

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Stack MixedWidgets Test", 320, 360)
      val stack = Stack.create(win, Rectangle(20, 200, 280, 140))
      val button = Button.create("Go", win, Rectangle(20, 160, 140, 40))
      val label = Label.create("hello", win, Rectangle(20, 120, 200, 24))
      val box = CheckBox.create("show", win, Rectangle(20, 80, 200, 24))

      stack.id should not be 0L
      button.id should not be 0L
      label.id should not be 0L
      box.id should not be 0L

      // The stack is a sibling of the other widgets in the window.
      stack.children shouldBe empty