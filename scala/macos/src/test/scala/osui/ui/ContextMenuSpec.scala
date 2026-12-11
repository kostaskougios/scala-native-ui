package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.CheckState
import osui.common.UiComponent

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed context menu against a real AppKit carrier: its
 * items (plain lines, separators, tickable check items and the mutually
 * exclusive radio items of a radio group) are added / removed / counted in
 * order, the item events fire through the same dispatch the real click
 * reaches, and the attach hook round-trips — a menu written onto a widget is
 * reported back and installed on the widget's view natively, `None` takes it
 * back out, and a widget with no view of its own (an alert) carries the menu
 * on the Scala side only.
 *
 * The pop-up itself is a nested modal tracking session driven by the user and
 * cannot be exercised headlessly; the right-click hook and [[popUp]] are
 * demonstrated interactively by `osui.examples.ContextMenuExample`. Written
 * against the OS-neutral `osui.ui` API, and pinned onto one dedicated UI
 * thread because AppKit is not thread-safe; any throwable is rethrown on the
 * test thread so failures are never silently swallowed.
 */
class ContextMenuSpec extends AnyFlatSpec with Matchers:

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

  /** The number of items the menu's submenu holds natively. */
  private def nativeItemCount(menu: ContextMenu): Int =
    Ui.nativeBridge.nMenuGetItemCount(menu.nativeHandle)

  /** Whether a context menu is attached to the widget's view natively. */
  private def nativeIsAttached(widget: UiComponent): Boolean =
    Ui.nativeBridge.nContextMenuIsAttached(widget.nativeHandle)

  "ContextMenu" should "create an empty menu" in:
    startApp()
    onUi:
      val cm = ContextMenu.create()
      cm.id should not be 0L
      cm.items shouldBe empty
      nativeItemCount(cm) shouldBe 0

  it should "add items in the order they were added" in:
    startApp()
    onUi:
      val cm = ContextMenu.create()
      val copy = cm.addItem("Copy")
      cm.addSeparator()
      val wrap = cm.addCheckItem("Word Wrap", checked = false)
      val group = cm.addRadioGroup()
      val small = cm.addRadioItem("Small", group, selected = true)
      val large = cm.addRadioItem("Large", group, selected = false)

      // Every line is reported back in the order it was added ...
      cm.items.size shouldBe 5
      cm.items.map(_.title).toList shouldBe List("Copy", "", "Word Wrap", "Small", "Large")
      cm.items.head should be theSameInstanceAs copy
      cm.items(2) should be theSameInstanceAs wrap
      cm.items.last should be theSameInstanceAs large

      // ... and the native submenu count agrees.
      nativeItemCount(cm) shouldBe 5

  it should "remove an item from the menu" in:
    startApp()
    onUi:
      val cm = ContextMenu.create()
      cm.addItem("Copy")
      val paste = cm.addItem("Paste")
      cm.addItem("Quit")

      cm.removeItem(paste)
      cm.items.map(_.title).toList shouldBe List("Copy", "Quit")
      nativeItemCount(cm) shouldBe 2
      cm.items should not contain paste

      // Removing the same item twice is a no-op the second time.
      cm.removeItem(paste)
      cm.items.size shouldBe 2
      nativeItemCount(cm) shouldBe 2

  it should "fire an action event when a plain item is activated" in:
    startApp()
    onUi:
      val cm = ContextMenu.create()
      val item = cm.addItem("Copy")

      var fired = 0
      var seenId = -1L
      item.onAction: e =>
        fired += 1
        seenId = e.componentId

      Ui.simulateMenuItemClick(item)

      fired shouldBe 1
      seenId shouldBe item.id

  it should "round-trip a check item's state" in:
    startApp()
    onUi:
      val cm = ContextMenu.create()
      val item = cm.addCheckItem("Word Wrap", checked = false)

      item.checked shouldBe false
      item.checked = true
      item.isChecked shouldBe true

      // A programmatic write moves the state but fires nothing.
      var fired = 0
      item.onStateChanged(_ => fired += 1)
      item.checked = false
      fired shouldBe 0

  it should "fire a toggle event when a check item is toggled" in:
    startApp()
    onUi:
      val cm = ContextMenu.create()
      val item = cm.addCheckItem("Word Wrap", checked = false)

      var toggles = 0
      var seenOld = CheckState.On
      var seenNew = CheckState.On
      item.onStateChanged: e =>
        toggles += 1
        seenOld = e.oldState
        seenNew = e.newState

      Ui.simulateMenuToggle(item)

      toggles shouldBe 1
      seenOld shouldBe CheckState.Off
      seenNew shouldBe CheckState.On
      item.checked shouldBe true

  it should "enforce radio exclusivity when a member is selected" in:
    startApp()
    onUi:
      val cm = ContextMenu.create()
      val group = cm.addRadioGroup()
      val small = cm.addRadioItem("Small", group, selected = true)
      val large = cm.addRadioItem("Large", group, selected = false)

      group.items.map(_.title).toList shouldBe List("Small", "Large")
      group.selectedIndex shouldBe 0

      var fired = 0
      var seenIndex = -2
      group.onSelectionChanged: e =>
        fired += 1
        seenIndex = e.selectedIndex

      // Selecting the other member reports its index and clears the first.
      Ui.simulateMenuSelect(large)
      fired shouldBe 1
      seenIndex shouldBe 1
      large.selected shouldBe true
      small.selected shouldBe false
      group.selectedIndex shouldBe 1

  it should "attach its menu to a widget and round-trip it" in:
    startApp()
    onUi:
      val win = Window.create("Attach Test", 320, 200)
      val btn = Button.create("Click", win)

      // A fresh widget carries no menu.
      btn.contextMenu shouldBe empty
      nativeIsAttached(btn) shouldBe false

      val cm = ContextMenu.create()
      btn.contextMenu = Some(cm)

      // The written menu is reported back ...
      btn.contextMenu shouldBe defined
      btn.contextMenu.get should be theSameInstanceAs cm

      // ... and installed on the widget's view natively.
      nativeIsAttached(btn) shouldBe true

  it should "detach its menu when None is written" in:
    startApp()
    onUi:
      val win = Window.create("Detach Test", 320, 200)
      val btn = Button.create("Click", win)
      btn.contextMenu = Some(ContextMenu.create())

      btn.contextMenu = None

      btn.contextMenu shouldBe empty
      nativeIsAttached(btn) shouldBe false

  it should "replace one attached menu with another" in:
    startApp()
    onUi:
      val win = Window.create("Replace Test", 320, 200)
      val btn = Button.create("Click", win)
      val first = ContextMenu.create()
      val second = ContextMenu.create()
      first.addItem("One")
      second.addItem("Two")

      btn.contextMenu = Some(first)
      btn.contextMenu = Some(second)

      // The second menu is the one attached; the first keeps its items.
      btn.contextMenu.get should be theSameInstanceAs second
      nativeIsAttached(btn) shouldBe true
      nativeItemCount(first) shouldBe 1
      nativeItemCount(second) shouldBe 1

  it should "keep its items after detaching" in:
    startApp()
    onUi:
      val win = Window.create("Keep Test", 320, 200)
      val btn = Button.create("Click", win)
      val cm = ContextMenu.create()
      val item = cm.addItem("Copy")

      btn.contextMenu = Some(cm)
      btn.contextMenu = None

      // A detached menu is headless again: its items live on.
      cm.items.map(_.title).toList shouldBe List("Copy")
      nativeItemCount(cm) shouldBe 1
      cm.items.head should be theSameInstanceAs item

  it should "attach to a window (its content view)" in:
    startApp()
    onUi:
      val win = Window.create("Window Attach Test", 320, 200)
      val cm = ContextMenu.create()
      cm.addItem("Close")

      win.contextMenu = Some(cm)

      win.contextMenu.get should be theSameInstanceAs cm
      nativeIsAttached(win) shouldBe true

  it should "carry no native menu for an alert (no view of its own)" in:
    startApp()
    onUi:
      val alert = Alert.create("Test", Seq("OK"))
      val cm = ContextMenu.create()

      // An alert is a message box, not a view: it carries the menu on the
      // Scala side, and the native attach is a no-op.
      alert.contextMenu = Some(cm)
      alert.contextMenu.get should be theSameInstanceAs cm
      nativeIsAttached(alert) shouldBe false

      alert.contextMenu = None
      alert.contextMenu shouldBe empty