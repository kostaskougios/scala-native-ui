package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.ui.Ui

import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * The app icon: the launcher carries a representative icon — the same
 * resource the boot sets on the application — and it loads and applies
 * without error. AppKit is not thread-safe, so the native call is pinned
 * onto one dedicated UI thread, as the host's own spec does.
 */
class IconSpec extends AnyFlatSpec with Matchers:

  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-icon-test-ui")
      t.setDaemon(true)
      t
  )

  private def onUi[T](body: => T): T =
    val result = new AtomicReference[Any](null)
    val error = new AtomicReference[Throwable](null)
    val latch = new CountDownLatch(1)
    val task = new Runnable:
      def run(): Unit =
        try result.set(body)
        catch
          case t if NonFatal(t) => error.set(t)
        finally latch.countDown()
    ui.submit(task)
    if !latch.await(30, TimeUnit.SECONDS) then
      throw new AssertionError("Timed out waiting for UI thread task")
    val e = error.get()
    if e != null then throw new RuntimeException(e)
    result.get().asInstanceOf[T]

  it should "load the icon resource and set it on the application" in:
    onUi(Ui.start())
    onUi:
      val stream = getClass.getResourceAsStream("/aide-icon.png")
      stream should not be null
      val out = new ByteArrayOutputStream()
      val buf = new Array[Byte](4096)
      var n = stream.read(buf)
      while n > 0 do
        out.write(buf, 0, n)
        n = stream.read(buf)
      stream.close()
      val bytes = out.toByteArray
      // A PNG, not an empty file.
      bytes.length should be > 100
      (bytes(0) & 0xFF) shouldBe 0x89
      (bytes(1) & 0xFF) shouldBe 0x50
      (bytes(2) & 0xFF) shouldBe 0x4E
      (bytes(3) & 0xFF) shouldBe 0x47
      // Setting the icon must not throw.
      noException should be thrownBy Ui.setAppIcon(bytes)
