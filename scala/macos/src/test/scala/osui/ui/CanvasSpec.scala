package osui.ui

import osui.common.CanvasCommand
import osui.common.Rectangle
import osui.common.Rgb
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed canvas against a real AppKit drawing view: the
 * command list (every shape kind, fractional and negative coordinates, colours
 * at the range boundaries — an exact round-trip, since the encoded bytes are
 * kept verbatim), replacement and clearing, the empty text contract, enabled /
 * visibility, bounds, the forced-render path (the drawing code actually runs),
 * the codec's stop-at-malformed rule, isolation between canvases, and
 * coexistence with other widgets in one window.
 *
 * The canvas carries no events of its own — it is a pure display surface — so
 * there is no event dispatch to pin down here; the distinctive behaviour is the
 * exact command round-trip and the paint path.
 *
 * Written against the OS-neutral `osui.ui` API, and pinned onto one dedicated
 * UI thread because AppKit is not thread-safe; throwables are rethrown on the
 * test thread so failures are never silently swallowed.
 */
class CanvasSpec extends AnyFlatSpec with Matchers:

  // A few shapes reused across the tests.
  private val Blue = Rgb(0.2, 0.5, 0.85)
  private val Red = Rgb(0.9, 0.1, 0.1)
  private val LineA = CanvasCommand.Line(10.0, 20.0, 100.0, 120.0, Blue)
  private val RectA = CanvasCommand.Rect(30.0, 40.0, 80.0, 60.0, Red, filled = true)
  private val RectB = CanvasCommand.Rect(30.0, 40.0, 80.0, 60.0, Red, filled = false)
  private val OvalA = CanvasCommand.Oval(50.0, 50.0, 40.0, 40.0, Blue, filled = true)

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

  "Canvas" should "create a native canvas with the given commands" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Test", 400, 320)
      val canvas = Canvas.create(Seq(LineA), win)
      canvas.id should not be 0L
      canvas.commands.toList shouldBe List(LineA)
      // A canvas paints shapes, not text.
      canvas.text shouldBe ""

  it should "create a canvas with no commands" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Empty Test", 400, 320)
      val canvas = Canvas.create(Seq.empty, win)
      canvas.commands shouldBe empty

  it should "replace its commands" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Replace Test", 400, 320)
      val canvas = Canvas.create(Seq(LineA), win)
      canvas.commands = Seq(RectA, OvalA)
      canvas.commands.toList shouldBe List(RectA, OvalA)

  it should "clear its commands" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Clear Test", 400, 320)
      val canvas = Canvas.create(Seq(LineA, RectA), win)
      canvas.commands = Seq.empty
      canvas.commands shouldBe empty

  it should "round-trip every shape kind" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Shapes Test", 400, 320)
      val all = Seq(LineA, RectA, RectB, OvalA)
      val canvas = Canvas.create(all, win)
      canvas.commands.toList shouldBe all.toList

  it should "round-trip fractional and negative coordinates exactly" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Fractional Test", 400, 320)
      val tricky = Seq(
        CanvasCommand.Line(-3.25, 10.5, 0.125, 42.625, Blue),
        CanvasCommand.Rect(0.1, -0.2, 3.5, 4.25, Blue, filled = false),
        CanvasCommand.Oval(1000.75, -0.5, 0.0625, 2.0, Red, filled = true)
      )
      val canvas = Canvas.create(tricky, win)
      canvas.commands.toList shouldBe tricky.toList

  it should "round-trip colours at the range boundaries exactly" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Colors Test", 400, 320)
      val coloured = Seq(
        CanvasCommand.Line(0.0, 0.0, 1.0, 1.0, Rgb(0.0, 0.0, 0.0)),
        CanvasCommand.Rect(0.0, 0.0, 1.0, 1.0, Rgb(1.0, 1.0, 1.0, 0.5), filled = true),
        CanvasCommand.Oval(
          0.0, 0.0, 1.0, 1.0,
          Rgb(0.123456789, 0.987654321, 0.555555555),
          filled = false
        )
      )
      val canvas = Canvas.create(coloured, win)
      canvas.commands.toList shouldBe coloured.toList

  it should "report an empty text and ignore writes to it" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Text Test", 400, 320)
      val canvas = Canvas.create(Seq(LineA), win)
      canvas.text shouldBe ""
      // There is no title to set, so a write is ignored.
      canvas.text = "not a title"
      canvas.text shouldBe ""

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Enabled Test", 400, 320)
      val canvas = Canvas.create(Seq(LineA), win)
      canvas.isEnabled shouldBe true
      canvas.setEnabled(false)
      canvas.isEnabled shouldBe false
      canvas.setEnabled(true)
      canvas.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Visible Test", 400, 320)
      val canvas = Canvas.create(Seq(LineA), win)
      canvas.isVisible shouldBe true
      canvas.setVisible(false)
      canvas.isVisible shouldBe false
      canvas.setVisible(true)
      canvas.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Bounds Test", 400, 320)
      val canvas = Canvas.create(Seq(LineA), win, Rectangle(10, 20, 200, 150))

      val b = canvas.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 200
      b.height shouldBe 150

      canvas.setBounds(Rectangle(30, 40, 220, 170))
      val moved = canvas.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 220
      moved.height shouldBe 170

  it should "paint its commands when forced to render" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Render Test", 400, 320)
      val canvas = Canvas.create(Seq(LineA, RectA, OvalA), win)
      // AppKit's deferred display never runs without a run loop, so the paint
      // is forced; the drawing code (record parsing + bezier painting) must run
      // without error.
      val renders = Ui.forceCanvasRender(canvas)
      renders should be >= 1

  it should "paint again on each forced render" in:
    startApp()
    onUi:
      val win = Window.create("Canvas RenderSeq Test", 400, 320)
      val canvas = Canvas.create(Seq(LineA), win)
      val first = Ui.forceCanvasRender(canvas)
      val second = Ui.forceCanvasRender(canvas)
      second - first shouldBe 1

  it should "stop at a malformed record when decoding" in:
    startApp()
    onUi:
      // The codec's defensive rule, kept in lockstep with the native parser:
      // a truncated or unknown record stops the decode, and what came before
      // it is still reported.
      val good = CanvasCodec.encode(Seq(LineA, RectA))
      val truncated = good.take(good.length - 10)
      CanvasCodec.decode(truncated).toList shouldBe List(LineA)
      // An unknown opcode stops the decode immediately.
      CanvasCodec.decode(Array(0x7F.toByte, 1, 2, 3)).toList shouldBe empty

  it should "not share commands between canvases" in:
    startApp()
    onUi:
      val win = Window.create("Canvas Isolation Test", 400, 400)
      val a = Canvas.create(Seq(LineA), win, Rectangle(20, 200, 160, 120))
      val b = Canvas.create(Seq(RectA), win, Rectangle(200, 200, 160, 120))

      a.commands = Seq(OvalA)

      a.commands.toList shouldBe List(OvalA)
      b.commands.toList shouldBe List(RectA)

  it should "coexist with a label, button and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Canvas MixedWidgets Test", 400, 480)
      val canvas = Canvas.create(Seq(LineA, RectA), win, Rectangle(20, 240, 360, 200))
      val label = Label.create("status", win, Rectangle(20, 200, 360, 24))
      val button = Button.create("Go", win, Rectangle(20, 150, 160, 40))
      val box = CheckBox.create("extra", win, Rectangle(200, 150, 160, 40))

      val clicks = new AtomicInteger(0)
      button.onAction(_ => clicks.incrementAndGet())
      label.text = "ready"

      Ui.simulateClick(button)
      clicks.get() shouldBe 1

      Ui.forceCanvasRender(canvas) should be >= 1
      canvas.commands.toList shouldBe List(LineA, RectA)
      label.text shouldBe "ready"