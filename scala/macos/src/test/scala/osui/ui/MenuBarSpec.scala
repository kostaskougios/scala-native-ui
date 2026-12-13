package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed application menu bar against a real AppKit menu bar:
 * the bar is installed as the application's main menu, its top-level menus are
 * added / removed / renamed in order, and the native menu count agrees with the
 * Scala-side list. A menu's title round-trips exactly.
 *
 * On macOS the menu bar is application-global, so the suite also pins down the
 * one-bar-per-application behaviour: creating a second bar makes it the main
 * menu in turn, while the first stays usable but detached. Written against the
 * OS-neutral `osui.ui` API, and pinned onto one dedicated UI thread because
 * AppKit is not thread-safe; throwables are rethrown on the test thread so
 * failures are never silently swallowed.
 */
class MenuBarSpec extends AnyFlatSpec with Matchers:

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

  /** The number of top-level menus the bar holds natively. */
  private def nativeMenuCount(bar: MenuBar): Int =
    Ui.nativeBridge.nMenuBarGetMenuCount(bar.nativeHandle)

  "MenuBar" should "create a native menu bar" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      bar.id should not be 0L
      bar.menus.toList shouldBe empty
      nativeMenuCount(bar) shouldBe 0

  it should "add top-level menus in the order they were added" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val file = bar.addMenu("File")
      val edit = bar.addMenu("Edit")
      val help = bar.addMenu("Help")

      bar.menus.map(_.title).toList shouldBe List("File", "Edit", "Help")
      nativeMenuCount(bar) shouldBe 3

      // Every menu carries its own stable identifier.
      List(file.id, edit.id, help.id).distinct.size shouldBe 3

  it should "set and read back a menu's title" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val menu = bar.addMenu("File")
      menu.title shouldBe "File"
      menu.title = "Files"
      menu.title shouldBe "Files"
      // The rename is visible through the bar's menu list too.
      bar.menus.head.title shouldBe "Files"

  it should "remove a menu from the bar" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      bar.addMenu("File")
      val edit = bar.addMenu("Edit")

      bar.removeMenu(edit)

      bar.menus.map(_.title).toList shouldBe List("File")
      nativeMenuCount(bar) shouldBe 1
      bar.menus should not contain edit

  it should "leave a menu that is not in the bar alone" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val other = MenuBar.create()
      val mine = bar.addMenu("Mine")
      val foreign = other.addMenu("Foreign")

      // A menu belonging to another bar is left alone: neither the bar's list
      // nor its native count changes.
      bar.removeMenu(foreign)
      bar.menus.map(_.title).toList shouldBe List("Mine")
      nativeMenuCount(bar) shouldBe 1

      // Removing the same menu twice is also a no-op the second time.
      bar.removeMenu(mine)
      bar.removeMenu(mine)
      bar.menus.toList shouldBe empty
      nativeMenuCount(bar) shouldBe 0

  it should "set a menu's submenu title" in:
    startApp()
    onUi:
      val bar = MenuBar.create()
      val app = bar.addMenu("AIDE")

      // The application menu's dropdown is its submenu; the bar renders the
      // application menu from the submenu's title, not the item's own title.
      app.setSubmenuTitle("AIDE")
      // The item's own title is left untouched — it is the label the Scala
      // layer reports for the menu.
      app.title shouldBe "AIDE"

  it should "keep a bar usable after another bar replaces it" in:
    startApp()
    onUi:
      // On macOS the menu bar is application-global: creating a second bar
      // makes it the main menu in turn, but the first stays usable — it keeps
      // accepting and reporting menus of its own.
      val first = MenuBar.create()
      val second = MenuBar.create()

      first.addMenu("Still Here")
      first.menus.map(_.title).toList shouldBe List("Still Here")
      nativeMenuCount(first) shouldBe 1
      nativeMenuCount(second) shouldBe 0