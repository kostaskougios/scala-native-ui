package osui.ide.settings

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.BeforeAndAfterEach
import org.scalatest.matchers.should.Matchers
import osui.common.Appearance
import osui.common.Rgb
import osui.ide.IdeApp
import osui.ide.IdeWindow
import osui.ui.Button
import osui.ui.MenuItem
import osui.ui.RadioMenuItem
import osui.ui.TextField
import osui.ui.Ui

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

class ThemeAuthoringSpec extends AnyFlatSpec with Matchers with BeforeAndAfterEach:

  override protected def afterEach(): Unit =
    try osui.ui.Window.closeAllForTests()
    finally super.afterEach()

  private val ui = Executors.newSingleThreadExecutor(new ThreadFactory:
    override def newThread(r: Runnable): Thread =
      val thread = new Thread(r, "aide-theme-authoring-ui")
      thread.setDaemon(true)
      thread
  )

  private def onUi[T](body: => T): T =
    val result = new AtomicReference[Any](null)
    val error = new AtomicReference[Throwable](null)
    val latch = new CountDownLatch(1)
    val task = new Runnable:
      override def run(): Unit =
        try result.set(body)
        catch case t if NonFatal(t) => error.set(t)
        finally latch.countDown()
    ui.submit(task)
    if !latch.await(30, TimeUnit.SECONDS) then
      throw new AssertionError("Timed out waiting for UI thread task")
    Option(error.get()).foreach(t => throw new RuntimeException(t))
    result.get().asInstanceOf[T]

  private def startApp(): Unit = onUi(Ui.start())

  private def waitFor(what: String)(condition: => Boolean): Unit =
    val deadline = System.currentTimeMillis() + 10000
    while !condition do
      if System.currentTimeMillis() > deadline then
        throw new AssertionError(s"Timed out waiting for $what")
      Thread.sleep(20)

  "New Theme" should "create, edit, save and activate a YAML theme" in:
    startApp()
    val configDir = Files.createTempDirectory("aide-theme-authoring")
    val previousDir = sys.props.get("aide.settings.dir")
    val previousPoll = sys.props.get("aide.settings.poll")
    System.setProperty("aide.settings.dir", configDir.toString)
    System.setProperty("aide.settings.poll", "60000")

    var app: IdeApp = null
    var win: IdeWindow = null
    try
      onUi:
        app = IdeApp.boot()
        win = app.openWindow()
        val createItem = app.themesMenu.get.items.collectFirst {
          case item: MenuItem if item.title == IdeApp.NewThemeTitle => item
        }.get
        Ui.simulateMenuItemClick(createItem)
        val dialog = app.themeCreationDialog.get
        val field = dialog.children.collectFirst { case f: TextField => f }.get
        val create = dialog.children.collectFirst {
          case b: Button if b.text == IdeApp.NewThemeCreateTitle => b
        }.get

        Ui.simulateTextFieldEdit(field, "Aurora")
        Ui.simulateClick(create)

        val path = win.editorTabs.active.flatMap(_.path).get
        path shouldBe configDir.resolve("themes").resolve("aurora.yaml")
        Files.exists(path) shouldBe true
        app.settings.get("theme") shouldBe None

        val yaml =
          """displayName: Aurora
            |appearance: dark
            |background:
            |  red: 0.1
            |  green: 0.2
            |  blue: 0.3
            |foreground:
            |  red: 0.9
            |  green: 0.8
            |  blue: 0.7
            |""".stripMargin
        app.activeEditor.get.text = yaml
        app.activeEditor.get.save() shouldBe true
        Files.readString(path, StandardCharsets.UTF_8) shouldBe yaml

        val themeItem = app.themesMenu.get.items.collectFirst {
          case item: RadioMenuItem if item.title == "Aurora" => item
        }.get
        Ui.simulateMenuSelect(themeItem)
        app.settings.get("theme") shouldBe Some("aurora")
        app.themeCreationDialog shouldBe empty

      waitFor("the authored theme to apply") {
        app.activeTheme.id == "aurora" &&
        win.window.appearance == Appearance.Dark &&
        rgbClose(app.activeTheme.background, Rgb(0.1, 0.2, 0.3)) &&
        rgbClose(app.activeTheme.foreground, Rgb(0.9, 0.8, 0.7)) &&
        rgbClose(app.activeEditor.get.textArea.backgroundColor, Rgb(0.1, 0.2, 0.3)) &&
        rgbClose(app.activeEditor.get.textArea.foregroundColor, Rgb(0.9, 0.8, 0.7))
      }
      onUi:
        val area = app.activeEditor.get.textArea
        rgbClose(area.backgroundColor, Rgb(0.1, 0.2, 0.3)) shouldBe true
        rgbClose(area.foregroundColor, Rgb(0.9, 0.8, 0.7)) shouldBe true
    finally
      if app != null then onUi(app.shutdown())
      restoreProperty("aide.settings.dir", previousDir)
      restoreProperty("aide.settings.poll", previousPoll)

  private def rgbClose(actual: Rgb, expected: Rgb): Boolean =
    def close(a: Double, b: Double): Boolean = math.abs(a - b) < 0.001
    close(actual.red, expected.red) &&
    close(actual.green, expected.green) &&
    close(actual.blue, expected.blue)

  private def restoreProperty(key: String, previous: Option[String]): Unit =
    previous match
      case Some(value) => System.setProperty(key, value)
      case None        => System.clearProperty(key)
