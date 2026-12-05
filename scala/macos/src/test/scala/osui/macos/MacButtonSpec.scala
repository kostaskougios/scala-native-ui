package osui.macos

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.ActionEvent

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

/**
 * Verifies the JNI-backed macOS button against a real AppKit `NSButton`.
 *
 * All AppKit objects must be touched from a single, stable thread because
 * AppKit is not thread-safe. We therefore pin every UI operation onto one
 * dedicated daemon thread and run assertions there, capturing any throwable
 * and rethrowing it on the test thread so failures are never silently
 * swallowed.
 */
class MacButtonSpec extends AnyFlatSpec with Matchers {

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory {
    def newThread(r: Runnable): Thread = {
      val t = new Thread(r, "osui-test-ui")
      t.setDaemon(true)
      t
    }
  })

  /** Run `body` on the UI thread, propagating any exception to the caller. */
  private def onUi[T](body: => T): T = {
    val result = new AtomicReference[T](null.asInstanceOf[T])
    val error = new AtomicReference[Throwable](null)
    val latch = new CountDownLatch(1)
    val task = new Runnable {
      def run(): Unit = {
        try { result.set(body) }
        catch { case t: Throwable => error.set(t) }
        finally latch.countDown()
      }
    }
    ui.submit(task)
    if (!latch.await(30, TimeUnit.SECONDS)) {
      throw new AssertionError("Timed out waiting for UI thread task")
    }
    val e = error.get()
    if (e != null) throw new RuntimeException(e)
    result.get()
  }

  "MacButton" should "create a native button with the given title" in {
    onUi {
      val app = MacOs.start()
      app should not be 0L
      val win = MacWindow.create("Test", 320, 200)
      val btn = MacButton.create("Hello", win)
      val title = btn.text
      val id = btn.id
      title shouldBe "Hello"
      id should not be 0L
    }
  }

  it should "update and read back its title" in {
    onUi {
      val win = MacWindow.create("Title Test", 320, 200)
      val btn = MacButton.create("Start", win)
      btn.text = "Updated"
      btn.text shouldBe "Updated"
    }
  }

  it should "toggle enabled state" in {
    onUi {
      val win = MacWindow.create("Enabled Test", 320, 200)
      val btn = MacButton.create("Click", win)
      val before = btn.isEnabled
      btn.setEnabled(false)
      val disabled = btn.isEnabled
      btn.setEnabled(true)
      val reEnabled = btn.isEnabled
      before shouldBe true
      disabled shouldBe false
      reEnabled shouldBe true
    }
  }

  it should "invoke the action callback when the native click is fired" in {
    onUi {
      val win = MacWindow.create("Click Test", 320, 200)
      val btn = MacButton.create("Click", win)

      var fired = 0
      var seenId = -1L
      val listener = (e: ActionEvent) => {
        fired += 1
        seenId = e.componentId
      }
      btn.onAction(listener)

      MacOs.simulateClick(btn)

      fired shouldBe 1
      seenId shouldBe btn.id
    }
  }
}