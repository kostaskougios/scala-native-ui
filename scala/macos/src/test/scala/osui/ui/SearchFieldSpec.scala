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
 * Verifies the JNI-backed search field against a real AppKit NSSearchField:
 * the text surface (text, placeholder, editability), enabled/visibility,
 * bounds, the text-change event (fired for a user edit, silent for a
 * programmatic write), and the distinctive search-submit event (fired when the
 * user submits).
 *
 * A search field is a text field whose distinctive behaviour is the submit, so
 * the suite covers both event paths. Written against the OS-neutral `osui.ui`
 * API, and pinned onto one dedicated UI thread because AppKit is not
 * thread-safe; throwables are rethrown on the test thread so failures are never
 * silently swallowed.
 */
class SearchFieldSpec extends AnyFlatSpec with Matchers:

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

  "SearchField" should "create a native search field, empty and editable" in:
    startApp()
    onUi:
      val win = Window.create("Search Test", 320, 200)
      val field = SearchField.create(win)
      field.id should not be 0L
      // A search field starts empty.
      field.text shouldBe ""
      // Editable distinguishes it from a Label.
      field.isEditable shouldBe true

  it should "update and read back its text" in:
    startApp()
    onUi:
      val win = Window.create("SF Text Test", 320, 200)
      val field = SearchField.create(win)
      field.text = "written from scala"
      field.text shouldBe "written from scala"

  it should "round-trip its placeholder" in:
    startApp()
    onUi:
      val win = Window.create("SF Placeholder Test", 320, 200)
      val field = SearchField.create(win, placeholder = "Search...")
      field.placeholder shouldBe "Search..."

      field.placeholder = "Something else"
      field.placeholder shouldBe "Something else"

  it should "leave the placeholder empty when none is supplied" in:
    startApp()
    onUi:
      val win = Window.create("SF Placeholder Default", 320, 200)
      val field = SearchField.create(win)
      field.placeholder shouldBe ""

  it should "toggle editability" in:
    startApp()
    onUi:
      val win = Window.create("SF Editable Test", 320, 200)
      val field = SearchField.create(win)
      field.isEditable shouldBe true
      field.setEditable(false)
      field.isEditable shouldBe false
      field.setEditable(true)
      field.isEditable shouldBe true

  it should "toggle enabled state" in:
    startApp()
    onUi:
      val win = Window.create("SF Enabled Test", 320, 200)
      val field = SearchField.create(win)
      field.isEnabled shouldBe true
      field.setEnabled(false)
      field.isEnabled shouldBe false
      field.setEnabled(true)
      field.isEnabled shouldBe true

  it should "report and change its visibility" in:
    startApp()
    onUi:
      val win = Window.create("SF Visible Test", 320, 200)
      val field = SearchField.create(win)
      field.isVisible shouldBe true
      field.setVisible(false)
      field.isVisible shouldBe false
      field.setVisible(true)
      field.isVisible shouldBe true

  it should "round-trip its bounds through the native layer" in:
    startApp()
    onUi:
      val win = Window.create("SF Bounds Test", 320, 200)
      val field = SearchField.create(win, Rectangle(10, 20, 260, 28))

      val b = field.bounds
      b.x shouldBe 10
      b.y shouldBe 20
      b.width shouldBe 260
      b.height shouldBe 28

      field.setBounds(Rectangle(30, 40, 280, 32))
      val moved = field.bounds
      moved.x shouldBe 30
      moved.y shouldBe 40
      moved.width shouldBe 280
      moved.height shouldBe 32

  it should "fire a text-change event when the user edits" in:
    startApp()
    onUi:
      val win = Window.create("SF TextEvent Test", 320, 200)
      val field = SearchField.create(win)

      var fired = 0
      var seenId = -1L
      var seenOld = ""
      var seenNew = ""
      field.onTextChanged: e =>
        fired += 1
        seenId = e.componentId
        seenOld = e.oldValue
        seenNew = e.newValue

      Ui.simulateSearchFieldEdit(field, "hello")

      fired shouldBe 1
      seenId shouldBe field.id
      seenOld shouldBe ""
      seenNew shouldBe "hello"
      field.text shouldBe "hello"

  it should "not fire a text-change event when the text is set programmatically" in:
    startApp()
    onUi:
      val win = Window.create("SF Silent Test", 320, 200)
      val field = SearchField.create(win)

      val fired = new AtomicInteger(0)
      field.onTextChanged(_ => fired.incrementAndGet())

      // A programmatic write is not a user edit and must stay silent.
      field.text = "hello"
      fired.get() shouldBe 0
      field.text shouldBe "hello"

  it should "fire a search event when the user submits" in:
    startApp()
    onUi:
      val win = Window.create("SF SearchEvent Test", 320, 200)
      val field = SearchField.create(win)
      field.text = "query"

      var fired = 0
      var seenId = -1L
      var seenAction = ""
      field.onSearch: e =>
        fired += 1
        seenId = e.componentId
        seenAction = e.actionName

      Ui.simulateSearchFieldSearch(field)

      fired shouldBe 1
      seenId shouldBe field.id
      // The submit carries the field's current text as the activation.
      seenAction shouldBe "query"

  it should "not fire a search event for a text edit" in:
    startApp()
    onUi:
      val win = Window.create("SF EditNoSearch Test", 320, 200)
      val field = SearchField.create(win)

      val searchFired = new AtomicInteger(0)
      field.onSearch(_ => searchFired.incrementAndGet())

      // Typing is not a submit.
      Ui.simulateSearchFieldEdit(field, "hello")
      searchFired.get() shouldBe 0

  it should "notify every text listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("SF MultiText Test", 320, 200)
      val field = SearchField.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      field.onTextChanged(_ => first.incrementAndGet())
      field.onTextChanged(_ => second.incrementAndGet())

      Ui.simulateSearchFieldEdit(field, "hello")

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "notify every search listener exactly once" in:
    startApp()
    onUi:
      val win = Window.create("SF MultiSearch Test", 320, 200)
      val field = SearchField.create(win)

      val first = new AtomicInteger(0)
      val second = new AtomicInteger(0)
      field.onSearch(_ => first.incrementAndGet())
      field.onSearch(_ => second.incrementAndGet())

      Ui.simulateSearchFieldSearch(field)

      first.get() shouldBe 1
      second.get() shouldBe 1

  it should "stop notifying a text listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("SF OffText Test", 320, 200)
      val field = SearchField.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = field.onTextChanged(_ => kept.incrementAndGet())
      val removedSub = field.onTextChanged(_ => removed.incrementAndGet())

      field.offTextChanged(removedSub)

      Ui.simulateSearchFieldEdit(field, "hello")

      kept.get() shouldBe 1
      removed.get() shouldBe 0

  it should "stop notifying a search listener that has been removed" in:
    startApp()
    onUi:
      val win = Window.create("SF OffSearch Test", 320, 200)
      val field = SearchField.create(win)

      val kept = new AtomicInteger(0)
      val removed = new AtomicInteger(0)
      val keptSub = field.onSearch(_ => kept.incrementAndGet())
      val removedSub = field.onSearch(_ => removed.incrementAndGet())

      field.offSearch(removedSub)

      Ui.simulateSearchFieldSearch(field)

      kept.get() shouldBe 1
      removed.get() shouldBe 0

  it should "not fire events for a different search field" in:
    startApp()
    onUi:
      val win = Window.create("SF Isolation Test", 320, 320)
      val a = SearchField.create(win, Rectangle(20, 240, 260, 28))
      val b = SearchField.create(win, Rectangle(20, 190, 260, 28))

      val textHits = new AtomicInteger(0)
      val searchHits = new AtomicInteger(0)
      a.onTextChanged(_ => textHits.incrementAndGet())
      a.onSearch(_ => searchHits.incrementAndGet())

      Ui.simulateSearchFieldEdit(b, "hello")
      Ui.simulateSearchFieldSearch(b)
      textHits.get() shouldBe 0
      searchHits.get() shouldBe 0

      Ui.simulateSearchFieldEdit(a, "hello")
      Ui.simulateSearchFieldSearch(a)
      textHits.get() shouldBe 1
      searchHits.get() shouldBe 1

  it should "coexist with a button, label and check box in one window" in:
    startApp()
    onUi:
      val win = Window.create("SF MixedWidgets Test", 320, 360)
      val field = SearchField.create(win, Rectangle(20, 280, 260, 28))
      val label = Label.create("search me", win, Rectangle(20, 250, 200, 24))
      val box = CheckBox.create("show details", win, Rectangle(20, 220, 200, 24))
      val button = Button.create("Go", win, Rectangle(20, 160, 140, 40))

      field.onSearch(e => label.text = s"searched: ${field.text}")
      box.onStateChanged(_ => ())
      button.onAction(_ => ())

      Ui.simulateSearchFieldEdit(field, "scala")
      Ui.simulateSearchFieldSearch(field)
      label.text shouldBe "searched: scala"
      field.text shouldBe "scala"