package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed standard editing actions and key equivalents on a
 * menu item against a real AppKit `NSMenuItem`: a standard action turns the
 * item into a responder-chain editing command (cut / copy / paste / select all /
 * undo / redo) whose name round-trips through the test getter, and a key
 * equivalent attaches the shortcut the item shows and answers to.
 *
 * The responder-chain routing itself needs a live event loop and a focused
 * widget, so the headless suite pins down the one thing it can observe — the
 * action name — plus that neither change disturbs the item's title. Written
 * against the OS-neutral `osui.ui` API, and pinned onto one dedicated UI thread
 * because AppKit is not thread-safe; throwables are rethrown on the test thread
 * so failures are never silently swallowed.
 */
class MenuItemActionSpec extends AnyFlatSpec with Matchers:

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

  /** A fresh bar with one empty "Edit" menu. */
  private def freshMenu(): Menu =
    val bar = MenuBar.create()
    bar.addMenu("Edit")

  /** The item's standard action name, as the native layer reports it. */
  private def actionName(item: MenuItem): String =
    Ui.nativeBridge.nMenuItemGetActionName(item.nativeHandle)

  "MenuItem standard action" should "round-trip each recognized action name" in:
    startApp()
    onUi:
      val menu = freshMenu()
      List("undo", "redo", "cut", "copy", "paste", "selectAll").foreach: name =>
        val item = menu.addItem(name)
        item.setStandardAction(name)
        actionName(item) shouldBe name

  it should "leave an unrecognized name unchanged" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addItem("Open")
      // A plain item carries no standard action to begin with.
      actionName(item) shouldBe ""
      // An unrecognized name is ignored, so the item keeps carrying none.
      item.setStandardAction("bogus")
      actionName(item) shouldBe ""

  it should "keep the item's title when it becomes a standard action" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addItem("Copy")
      // Turning the item into a standard action swaps its target / action for
      // the responder-chain selector; the title is untouched. (The responder-
      // chain routing itself needs a live event loop and a focused widget, so
      // the headless suite pins down the action name and the title.)
      item.setStandardAction("copy")
      actionName(item) shouldBe "copy"
      item.title shouldBe "Copy"

  "MenuItem key equivalent" should "accept a shortcut without disturbing the title" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addItem("Save")

      item.setKeyEquivalent("s", osui.common.KeyModifiers.Meta)
      // The shortcut is attached; the title is untouched.
      item.title shouldBe "Save"

      // Removing the shortcut (empty characters) is also accepted.
      item.setKeyEquivalent("", osui.common.KeyModifiers.Meta)
      item.title shouldBe "Save"

  it should "accept each modifier combination" in:
    startApp()
    onUi:
      val menu = freshMenu()
      val item = menu.addItem("Find")
      // Every modifier bit maps onto the toolkit's flags without error.
      item.setKeyEquivalent("f", osui.common.KeyModifiers.Meta)
      item.setKeyEquivalent("f", osui.common.KeyModifiers.Shift)
      item.setKeyEquivalent("f", osui.common.KeyModifiers.Control)
      item.setKeyEquivalent("f", osui.common.KeyModifiers.Alt)
      item.setKeyEquivalent("f", osui.common.KeyModifiers.Meta | osui.common.KeyModifiers.Shift)
      item.title shouldBe "Find"