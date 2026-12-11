package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import osui.common.CheckState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed menu dropdown against a real AppKit submenu: plain
 * items, separators, tickable check items and the mutually exclusive radio
 * items of a radio group are added / removed / renamed in order, the native
 * submenu count agrees with the Scala-side list, and the activation / toggle /
 * selection events fire (and stop firing) as listeners come and go.
 *
 * The event paths are exercised through the simulate helpers, which route each
 * change through the same native callback the real click reaches, so no live
 * mouse or event loop is needed. Written against the OS-neutral `osui.ui` API,
 * and pinned onto one dedicated UI thread because AppKit is not thread-safe;
 * throwables are rethrown on the test thread so failures are never silently
 * swallowed.
 */
class MenuItemSpec extends AnyFlatSpec with Matchers:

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

  /** The number of dropdown items the menu holds natively. */
  private def nativeItemCount(menu: Menu): Int =
    Ui.nativeBridge.nMenuGetItemCount(menu.nativeHandle)

  /** A fresh bar with one empty "File" menu. */
  private def freshMenu(): Menu =
    val bar = MenuBar.create()
    bar.addMenu("File")

  "MenuItem" should "add plain items in the order they were added" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val open = menu.addItem("Open...")
      val save = menu.addItem("Save")

      menu.items.map(_.title).toList shouldBe List("Open...", "Save")
      nativeItemCount(menu) shouldBe 2
      // Every item carries its own stable identifier.
      List(open.id, save.id).distinct.size shouldBe 2

  it should "round-trip an item's title" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addItem("Open")
      item.title shouldBe "Open"
      item.title = "Open…"
      item.title shouldBe "Open…"
      // The rename is visible through the menu's item list too.
      menu.items.head.title shouldBe "Open…"

  it should "add separators as items" in:
    startApp()
    onUi:
      val menu = freshMenu()
      menu.addItem("Open")
      val sep = menu.addSeparator()
      menu.addItem("Quit")

      // A separator is a line like any other: it is reported and counted.
      menu.items.size shouldBe 3
      nativeItemCount(menu) shouldBe 3

      // ... and it can be taken back out again.
      menu.removeItem(sep)
      menu.items.size shouldBe 2
      nativeItemCount(menu) shouldBe 2
      menu.items.map(_.title).toList shouldBe List("Open", "Quit")

  it should "remove an item from the menu" in:
    startApp()
    onUi:
      val menu = freshMenu()
      menu.addItem("Open")
      val save = menu.addItem("Save")
      menu.addItem("Quit")

      menu.removeItem(save)
      menu.items.map(_.title).toList shouldBe List("Open", "Quit")
      nativeItemCount(menu) shouldBe 2
      menu.items should not contain save

      // Removing the same item twice is a no-op the second time.
      menu.removeItem(save)
      menu.items.size shouldBe 2
      nativeItemCount(menu) shouldBe 2

  it should "fire an action event when a plain item is activated" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addItem("Open")

      var fired = 0
      var seenId = -1L
      item.onAction: e =>
        fired += 1
        seenId = e.componentId

      Ui.simulateMenuItemClick(item)

      fired shouldBe 1
      seenId shouldBe item.id

  it should "stop firing after the action listener is removed" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addItem("Open")

      var fired = 0
      val sub = item.onAction(_ => fired += 1)
      Ui.simulateMenuItemClick(item)
      fired shouldBe 1

      item.offAction(sub)
      Ui.simulateMenuItemClick(item)
      fired shouldBe 1

  "CheckMenuItem" should "round-trip its checked state" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val on = menu.addCheckItem("Word Wrap", checked = true)
      val off = menu.addCheckItem("Line Numbers", checked = false)

      on.checked shouldBe true
      off.checked shouldBe false

      on.checked = false
      off.checked = true
      on.isChecked shouldBe false
      off.isChecked shouldBe true
      nativeItemCount(menu) shouldBe 2

  it should "stay silent on a programmatic write" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addCheckItem("Word Wrap", checked = false)

      var fired = 0
      item.onStateChanged(_ => fired += 1)

      // A programmatic write moves the state but fires nothing.
      item.checked = true
      fired shouldBe 0
      item.checked shouldBe true

  it should "fire a toggle event when the user toggles it" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addCheckItem("Word Wrap", checked = false)

      var toggles = 0
      var seenOld = CheckState.On
      var seenNew = CheckState.On
      item.onStateChanged: e =>
        toggles += 1
        seenOld = e.oldState
        seenNew = e.newState

      // Off -> On.
      Ui.simulateMenuToggle(item)
      toggles shouldBe 1
      seenOld shouldBe CheckState.Off
      seenNew shouldBe CheckState.On
      item.checked shouldBe true

      // On -> Off.
      Ui.simulateMenuToggle(item)
      toggles shouldBe 2
      seenOld shouldBe CheckState.On
      seenNew shouldBe CheckState.Off
      item.checked shouldBe false

  it should "fire the activation event alongside the toggle" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addCheckItem("Word Wrap", checked = false)

      var actions = 0
      var toggles = 0
      item.onAction(_ => actions += 1)
      item.onStateChanged(_ => toggles += 1)

      // Activating a check item does both: it fires its activation event and
      // moves its state, the same pair AppKit reports.
      Ui.simulateMenuToggle(item)
      actions shouldBe 1
      toggles shouldBe 1
      item.checked shouldBe true

  it should "stop firing after the toggle listener is removed" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addCheckItem("Word Wrap", checked = false)

      var fired = 0
      val sub = item.onStateChanged(_ => fired += 1)
      Ui.simulateMenuToggle(item)
      fired shouldBe 1

      item.offStateChanged(sub)
      Ui.simulateMenuToggle(item)
      fired shouldBe 1

  "MenuRadioGroup" should "enforce exclusivity when a member is selected" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val menu = bar.addMenu("Size")
      val group = menu.addRadioGroup()
      val small = menu.addRadioItem("Small", group, selected = false)
      val medium = menu.addRadioItem("Medium", group, selected = false)
      val large = menu.addRadioItem("Large", group, selected = false)

      group.items.map(_.title).toList shouldBe List("Small", "Medium", "Large")
      group.selectedIndex shouldBe -1
      group.selected shouldBe None

      var fired = 0
      var seenIndex = -2
      group.onSelectionChanged: e =>
        fired += 1
        seenIndex = e.selectedIndex

      // Selecting the middle member reports its index and clears the others.
      Ui.simulateMenuSelect(medium)
      fired shouldBe 1
      seenIndex shouldBe 1
      medium.selected shouldBe true
      small.selected shouldBe false
      large.selected shouldBe false

      // Selecting another clears the previous one.
      Ui.simulateMenuSelect(large)
      fired shouldBe 2
      seenIndex shouldBe 2
      large.selected shouldBe true
      medium.selected shouldBe false

  it should "not re-fire the selection event for the already-selected member" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val menu = bar.addMenu("Size")
      val group = menu.addRadioGroup()
      val small = menu.addRadioItem("Small", group, selected = false)
      val medium = menu.addRadioItem("Medium", group, selected = false)

      var fired = 0
      group.onSelectionChanged(_ => fired += 1)

      Ui.simulateMenuSelect(medium)
      fired shouldBe 1

      // Clicking the already-selected member reports nothing new.
      Ui.simulateMenuSelect(medium)
      fired shouldBe 1
      medium.selected shouldBe true

  it should "keep a programmatically selected member silent" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val menu = bar.addMenu("Size")
      val group = menu.addRadioGroup()
      val small = menu.addRadioItem("Small", group, selected = false)
      val medium = menu.addRadioItem("Medium", group, selected = false)
      val large = menu.addRadioItem("Large", group, selected = false)

      var fired = 0
      group.onSelectionChanged(_ => fired += 1)

      // A programmatic selection is silent...
      group.selectIndex(1)
      fired shouldBe 0
      group.selectedIndex shouldBe 1
      medium.selected shouldBe true
      small.selected shouldBe false
      large.selected shouldBe false

      // ... but a later user click still reports.
      Ui.simulateMenuSelect(large)
      fired shouldBe 1
      group.selectedIndex shouldBe 2

  it should "report the currently selected member" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val menu = bar.addMenu("Size")
      val group = menu.addRadioGroup()
      menu.addRadioItem("Small", group, selected = true)
      val medium = menu.addRadioItem("Medium", group, selected = false)

      group.selected shouldBe defined
      group.selected.foreach(_ should not be medium)

      group.selectIndex(1)
      group.selected shouldBe defined
      group.selected.foreach(_ shouldBe medium)

  it should "stop firing after the selection listener is removed" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val menu = bar.addMenu("Size")
      val group = menu.addRadioGroup()
      val small = menu.addRadioItem("Small", group, selected = false)
      val medium = menu.addRadioItem("Medium", group, selected = false)

      var fired = 0
      val sub = group.onSelectionChanged(_ => fired += 1)
      Ui.simulateMenuSelect(medium)
      fired shouldBe 1

      group.offSelectionChanged(sub)
      Ui.simulateMenuSelect(small)
      fired shouldBe 1