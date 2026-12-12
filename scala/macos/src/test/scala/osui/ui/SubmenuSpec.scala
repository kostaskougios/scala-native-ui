package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed submenu against a real AppKit submenu: a submenu is a
 * menu item carrying its own nested menu, appended to the parent's dropdown;
 * the returned menu is itself a full menu whose items — and further submenus —
 * are added through the same API, so a menu tree of any depth can be built.
 *
 * The Scala-side `items` lists a menu's own actionable lines; a submenu carrier
 * is a line in the native dropdown but is reached through [[Menu.addSubmenu]]
 * rather than reported back in the parent's `items`, so the native dropdown
 * count (probed here) runs ahead of the Scala-side list by one per submenu.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class SubmenuSpec extends AnyFlatSpec with Matchers:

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

  /** A fresh bar with one empty "File" menu. */
  private def freshMenu(): Menu =
    val bar = MenuBar.create()
    bar.addMenu("File")

  /** The number of dropdown lines the menu holds natively. */
  private def nativeItemCount(menu: Menu): Int =
    Ui.nativeBridge.nMenuGetItemCount(menu.nativeHandle)

  "Submenu" should "be added to a menu and carry its title" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val format = menu.addSubmenu("Format")

      format.title shouldBe "Format"
      // The submenu is a menu in its own right, with its own stable id.
      format.id should not be 0L
      format.id should not be menu.id
      // A fresh submenu is empty.
      format.items.toList shouldBe empty

  it should "hold items added to it through the same API" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val format = menu.addSubmenu("Format")

      val bold = format.addItem("Bold")
      val italic = format.addItem("Italic")

      format.items.map(_.title).toList shouldBe List("Bold", "Italic")
      nativeItemCount(format) shouldBe 2
      // The carrier is the one line the parent's dropdown holds.
      nativeItemCount(menu) shouldBe 1
      List(bold.id, italic.id).distinct.size shouldBe 2

  it should "nest submenus to any depth" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val format = menu.addSubmenu("Format")
      val text = format.addSubmenu("Text")
      val more = text.addSubmenu("More")

      more.addItem("Deep")

      // Each level's dropdown holds the carrier added to it, and the deepest
      // item lands in the deepest submenu — the same API serves every level.
      nativeItemCount(format) shouldBe 1   // the "Text" carrier
      nativeItemCount(text) shouldBe 1     // the "More" carrier
      nativeItemCount(more) shouldBe 1     // the "Deep" item
      more.items.map(_.title).toList shouldBe List("Deep")

  it should "mix plain items and a submenu in one dropdown" in:
    startApp()
    onUi:
      val menu = freshMenu()
      menu.addItem("Open")
      val format = menu.addSubmenu("Format")
      menu.addItem("Save")

      // The Scala-side list reports the menu's own actionable lines; the native
      // dropdown also carries the submenu, so its count runs one ahead.
      menu.items.map(_.title).toList shouldBe List("Open", "Save")
      nativeItemCount(menu) shouldBe 3
      format.title shouldBe "Format"

  it should "round-trip a submenu's title" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val format = menu.addSubmenu("Format")
      format.title = "Formatting"
      format.title shouldBe "Formatting"