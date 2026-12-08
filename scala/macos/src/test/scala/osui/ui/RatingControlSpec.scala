package osui.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.Rectangle

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * Verifies the JNI-backed rating control against a real AppKit composite (a
 * row of star buttons): the rating (read straight off the target), the clamp
 * of an out-of-range write, the text contract (rating as text / parse-back
 * write), enabled/visibility, bounds, and the rating-change event (fired for a
 * user rating, silent for a programmatic write and for a re-rating).
 *
 * AppKit has no dedicated rating control, so this is the first composite
 * widget; the suite still runs against the OS-neutral `osui.ui` API and is
 * pinned onto one dedicated UI thread because AppKit is not thread-safe.
 * Throwables are rethrown on the test thread so failures are never silently
 * swallowed.
 */
class RatingControlSpec extends AnyFlatSpec with Matchers:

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

  "RatingControl" should "create a native rating control, unrated" in:
    startApp()
    onUi:
      val win = Window.create("Rating Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)
      rating.id should not be 0L
      rating.maxRating shouldBe 5
      // A fresh control is unrated.
      rating.rating shouldBe 0

  it should "carry the max rating it was created with" in:
    startApp()
    onUi:
      val win = Window.create("Rating Max Test", 320, 240)
      RatingControl.create(win, maxRating = 3).maxRating shouldBe 3
      RatingControl.create(win, maxRating = 10).maxRating shouldBe 10

  it should "round-trip the rating through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Rating Value Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)

      rating.rating = 3
      rating.rating shouldBe 3

      rating.rating = 0
      rating.rating shouldBe 0

      rating.rating = 5
      rating.rating shouldBe 5

  it should "clamp an out-of-range rating into the range" in:
    startApp()
    onUi:
      val win = Window.create("Rating Clamp Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)

      // Above the maximum settles at the maximum ...
      rating.rating = 9
      rating.rating shouldBe 5

      // ... and below the minimum at zero (unrated).
      rating.rating = -3
      rating.rating shouldBe 0

  it should "round-trip its rating as text" in:
    startApp()
    onUi:
      val win = Window.create("Rating Text Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)

      // Unrated: the text is the rating rendered as a string.
      rating.text shouldBe "0"

      rating.rating = 3
      rating.text shouldBe "3"

      // Writing the text moves the rating, silently.
      rating.text = "4"
      rating.rating shouldBe 4

      // Writing text that is not a number is ignored.
      rating.text = "not a number"
      rating.rating shouldBe 4

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("Rating Enabled Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)
      rating.isEnabled shouldBe true
      rating.setEnabled(false)
      rating.isEnabled shouldBe false
      rating.setEnabled(true)
      rating.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("Rating Visible Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)
      rating.isVisible shouldBe true
      rating.setVisible(false)
      rating.isVisible shouldBe false
      rating.setVisible(true)
      rating.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("Rating Bounds Test", 320, 240)
      val rating = RatingControl.create(win, Rectangle(10, 20, 220, 28), maxRating = 5)

      val b = rating.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 220
      b.height shouldBe 28

      rating.setBounds(Rectangle(30, 40, 240, 32))
      val moved = rating.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 240
      moved.height shouldBe 32

  it should "fire a rating event when the user rates" in:
    startApp()
    onUi:
      val win = Window.create("Rating SelEvent Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)

      var fired = 0
      var seenId = -1L
      var seenRating = -1
      rating.onRatingChanged: e =>
        fired += 1
        seenId = e.componentId
        seenRating = e.rating

      Ui.simulateRatingChange(rating, 3)

      fired shouldBe 1
      seenId shouldBe rating.id
      seenRating shouldBe 3
      rating.rating shouldBe 3

  it should "fire a rating event for each new rating" in:
    startApp()
    onUi:
      val win = Window.create("Rating SelEventSeq Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)

      val seen = new AtomicInteger(-1)
      val fired = new AtomicInteger(0)
      rating.onRatingChanged: e =>
        fired.incrementAndGet()
        seen.set(e.rating)

      Ui.simulateRatingChange(rating, 1)
      fired.get() shouldBe 1
      seen.get() shouldBe 1

      Ui.simulateRatingChange(rating, 4)
      fired.get() shouldBe 2
      seen.get() shouldBe 4

  it should "not fire an event when the same rating is set twice" in:
    startApp()
    onUi:
      val win = Window.create("Rating Dedupe Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)

      val fired = new AtomicInteger(0)
      rating.onRatingChanged(_ => fired.incrementAndGet())

      Ui.simulateRatingChange(rating, 2)
      fired.get() shouldBe 1

      // Re-rating the same value does not move the rating, so it stays silent.
      Ui.simulateRatingChange(rating, 2)
      fired.get() shouldBe 1

  it should "not fire events when the rating is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("Rating Silent Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)

      val fired = new AtomicInteger(0)
      rating.onRatingChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user action and must stay silent.
      rating.rating = 3
      fired.get() shouldBe 0
      rating.rating shouldBe 3

      // Neither does writing the text.
      rating.text = "4"
      fired.get() shouldBe 0
      rating.rating shouldBe 4

  it should "notify every registered listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("Rating MultiListener Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      rating.onRatingChanged(_ => first.incrementAndGet())
      rating.onRatingChanged(_ => second.incrementAndGet())

      Ui.simulateRatingChange(rating, 3)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("Rating Off Test", 320, 240)
      val rating = RatingControl.create(win, maxRating = 5)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = rating.onRatingChanged(_ => kept.incrementAndGet())
      val removedSub = rating.onRatingChanged(_ => removed.incrementAndGet())

      rating.offRatingChanged(removedSub)

      Ui.simulateRatingChange(rating, 3)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

      rating.offRatingChanged(keptSub)
      Ui.simulateRatingChange(rating, 1)

      kept.get() shouldBe 1

  it should "not fire an event for a different rating control" in:
    startApp()
    onUi:
      val win = Window.create("Rating Isolation Test", 320, 320)
      val a = RatingControl.create(win, Rectangle(20, 240, 220, 28), maxRating = 5)
      val b = RatingControl.create(win, Rectangle(20, 190, 220, 28), maxRating = 5)

      val hits = new AtomicInteger(0)
      a.onRatingChanged(_ => hits.incrementAndGet())

      Ui.simulateRatingChange(b, 3)
      hits.get() shouldBe 0

      Ui.simulateRatingChange(a, 3)
      hits.get() shouldBe 1

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("Rating MixedWidgets Test", 320, 360)
      val rating = RatingControl.create(win, Rectangle(20, 280, 220, 28), maxRating = 5)
      val label = Label.create("rate me", win, Rectangle(20, 250, 200, 24))
      val box = CheckBox.create("show details", win, Rectangle(20, 220, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 160, 140, 40))

      rating.onRatingChanged(e => label.text = s"rated ${e.rating}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateRatingChange(rating, 4)
      label.text shouldBe "rated 4"
      rating.rating shouldBe 4