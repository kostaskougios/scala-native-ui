package osui.ui

import osui.common.Rectangle
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed image view against a real AppKit NSImageView: the
 * image bytes (an exact round-trip — the original encoded data is kept, since
 * re-encoding a decoded image is not byte-stable), replacement / clearing, the
 * empty text contract, enabled / visibility, bounds, and the click event (fired
 * for a user click, silent for a programmatic write, isolated from every other
 * widget in the window).
 *
 * The distinctive image-view behaviour — a plain NSImageView ignores the mouse,
 * so the native layer subclasses it to report a click — is pinned down through
 * the click event.
 *
 * The image bytes are produced in memory with `java.awt` / `javax.imageio` (pure
 * encoding; no display toolkit is touched). Written against the OS-neutral
 * `osui.ui` API, and pinned onto one dedicated UI thread because AppKit is not
 * thread-safe; throwables are rethrown on the test thread so failures are never
 * silently swallowed.
 */
class ImageViewSpec extends AnyFlatSpec with Matchers:

  // Two distinct in-memory PNGs, produced on the test thread (pure encoding,
  // before any AppKit work). They differ in colour, so their bytes differ and a
  // replacement is observable.
  private def makePng(rgb: Int): Array[Byte] =
    val img = new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB)
    var y = 0
    while y < 8 do
      var x = 0
      while x < 8 do
        img.setRGB(x, y, rgb)
        x += 1
      y += 1
    val out = new ByteArrayOutputStream()
    javax.imageio.ImageIO.write(img, "png", out)
    out.toByteArray

  private val PngA = makePng(0x3366CC)
  private val PngB = makePng(0xCC6633)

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

  "ImageView" should "create a native image view with the given image" in:
    startApp()
    onUi:
      val win = Window.create("ImageView Test", 300, 240)
      val view = ImageView.create(PngA, win)
      view.id should not be 0L
      view.image.sameElements(PngA) shouldBe true
      // An image view shows an image, not text.
      view.text shouldBe ""

  it should "replace and clear its image" in:
    startApp()
    onUi:
      val win = Window.create("ImageView Replace Test", 300, 240)
      val view = ImageView.create(PngA, win)
      view.image = PngB
      view.image.sameElements(PngB) shouldBe true
      // An empty array clears the image.
      view.image = Array.emptyByteArray
      view.image.isEmpty shouldBe true

  it should "report an empty text and ignore writes to it" in:
    startApp()
    onUi:
      val win = Window.create("ImageView Text Test", 300, 240)
      val view = ImageView.create(PngA, win)
      view.text shouldBe ""
      // There is no title to set, so a write is ignored.
      view.text = "not a title"
      view.text shouldBe ""

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("ImageView Enabled Test", 300, 240)
      val view = ImageView.create(PngA, win)
      view.isEnabled shouldBe true
      view.setEnabled(false)
      view.isEnabled shouldBe false
      view.setEnabled(true)
      view.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("ImageView Visible Test", 300, 240)
      val view = ImageView.create(PngA, win)
      view.isVisible shouldBe true
      view.setVisible(false)
      view.isVisible shouldBe false
      view.setVisible(true)
      view.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("ImageView Bounds Test", 300, 240)
      val view = ImageView.create(PngA, win, Rectangle(10, 20, 120, 90))

      val b = view.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 120
      b.height shouldBe 90

      view.setBounds(Rectangle(30, 40, 140, 110))
      val moved = view.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 140
      moved.height shouldBe 110

  it should "fire a click event when the image is clicked" in:
    startApp()
    onUi:
      val win = Window.create("ImageView Click Test", 300, 240)
      val view = ImageView.create(PngA, win)

      var fired = 0
      var seenId = -1L
      view.onAction: e =>
        fired += 1
        seenId = e.componentId

      Ui.simulateImageClick(view)

      fired shouldBe 1
      seenId shouldBe view.id

  it should "fire a click event for each click" in:
    startApp()
    onUi:
      val win = Window.create("ImageView ClickSeq Test", 300, 240)
      val view = ImageView.create(PngA, win)

      val fired = new AtomicInteger(0)
      view.onAction(_ => fired.incrementAndGet())

      Ui.simulateImageClick(view)
      fired.get() shouldBe 1

      Ui.simulateImageClick(view)
      fired.get() shouldBe 2

  it should "not fire events when the image is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("ImageView Silent Test", 300, 240)
      val view = ImageView.create(PngA, win)

      val fired = new AtomicInteger(0)
      view.onAction(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      view.image = PngB
      fired.get() shouldBe 0
      view.image.sameElements(PngB) shouldBe true

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("ImageView MultiListener Test", 300, 240)
      val view = ImageView.create(PngA, win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      view.onAction(_ => first.incrementAndGet())
      view.onAction(_ => second.incrementAndGet())

      Ui.simulateImageClick(view)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("ImageView Off Test", 300, 240)
      val view = ImageView.create(PngA, win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = view.onAction(_ => kept.incrementAndGet())
      val removedSub = view.onAction(_ => removed.incrementAndGet())

      view.offAction(removedSub)

      Ui.simulateImageClick(view)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      view.offAction(keptSub)
      Ui.simulateImageClick(view)

      kept.get() shouldBe 1

  it should "not fire an event for a different image view" in:
    startApp()
    onUi:
      val win = Window.create("ImageView Isolation Test", 300, 320)
      val a = ImageView.create(PngA, win, Rectangle(20, 180, 120, 90))
      val b = ImageView.create(PngB, win, Rectangle(160, 180, 120, 90))

      val hits = new AtomicInteger(0)
      a.onAction(_ => hits.incrementAndGet())

      Ui.simulateImageClick(b)
      hits.get() shouldBe 0

      Ui.simulateImageClick(a)
      hits.get() shouldBe 1

  it should "not share events with a button in one window" in:
    startApp()
    onUi:
      val win = Window.create("ImageView VsButton Test", 300, 320)
      val view = ImageView.create(PngA, win, Rectangle(20, 180, 120, 90))
      val button = Button.create("Go", win, Rectangle(20, 60, 120, 40))

      val viewHits = new AtomicInteger(0)
      val buttonHits = new AtomicInteger(0)
      view.onAction(_ => viewHits.incrementAndGet())
      button.onAction(_ => buttonHits.incrementAndGet())

      // The image view and the button share the click dispatch but keep their
      // events separate by native handle.
      Ui.simulateClick(button)
      viewHits.get() shouldBe 0
      buttonHits.get() shouldBe 1

      Ui.simulateImageClick(view)
      viewHits.get() shouldBe 1
      buttonHits.get() shouldBe 1

  it should "coexist with a list box, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("ImageView MixedWidgets Test", 300, 400)
      val view = ImageView.create(PngA, win, Rectangle(20, 280, 120, 90))
      val list = ListBox.create(Seq("Tea", "Coffee"), win, Rectangle(160, 280, 120, 90))
      val label = Label.create("click the icon", win, Rectangle(20, 240, 260, 24))
      val box = CheckBox.create("extra", win, Rectangle(20, 210, 120, 24))

      view.onAction(_ => label.text = "icon clicked")
      list.onSelectionChanged(_ => ())
      box.onStateChanged(_ => ())

      Ui.simulateImageClick(view)
      label.text shouldBe "icon clicked"