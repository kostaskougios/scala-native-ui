package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.UiMenu
import osui.ide.git.GitPlugin
import osui.ide.git.GitRunner
import osui.ui.Ui

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * The git plugin against a real boot: the "Git" menu appears exactly when the
 * open project is a configured git repository — added on the first repository,
 * kept single when the project moves between repositories, and taken back out
 * when the project changes to a plain directory or closes. The menu carries the
 * six operation lines, in order.
 *
 * AppKit is not thread-safe, so every native call is pinned onto one dedicated
 * UI thread, as the file tree plugin's spec does. The plugin is discovered
 * through the service file on this module's test classpath.
 */
class GitPluginSpec extends AnyFlatSpec with Matchers:

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-git-test-ui")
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

  /** Boots the shared NSApplication exactly once per JVM. */
  private def startApp(): Unit = onUi(Ui.start())

  /** A real git repository: initialised, with an identity set locally. */
  private def makeRepo(): Path =
    val dir = Files.createTempDirectory("aide-git-proj")
    GitRunner.run(dir, "init", "-q")
    GitRunner.run(dir, "config", "user.name", "AIDE Test")
    GitRunner.run(dir, "config", "user.email", "aide@test.invalid")
    dir

  /** A plain directory that is not a git repository. */
  private def makePlain(): Path = Files.createTempDirectory("aide-git-plain")

  /** The "Git" menus the bar holds — zero or one, by design. */
  private def gitMenus(app: IdeApp): Seq[UiMenu] =
    app.menuBar.menus.filter(_.title == GitPlugin.MenuTitle).toSeq

  "GitPlugin" should "not offer the Git menu with no project open" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      gitMenus(app) shouldBe empty

  it should "offer the Git menu when the project is a repository" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.setProject(makeRepo())
      val menus = gitMenus(app)
      menus should have length 1
      menus.head.items.map(_.title).toList shouldBe Seq(
        GitPlugin.StatusTitle, GitPlugin.StageTitle, GitPlugin.CommitTitle,
        GitPlugin.LogTitle, GitPlugin.PushTitle, GitPlugin.PullTitle
      )

  it should "not offer the Git menu when the project is not a repository" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.setProject(makePlain())
      gitMenus(app) shouldBe empty

  it should "keep a single Git menu when the project moves between repositories" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.setProject(makeRepo())
      app.setProject(makeRepo())
      gitMenus(app) should have length 1

  it should "take the Git menu back when the project changes to a plain directory" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.setProject(makeRepo())
      gitMenus(app) should have length 1
      app.setProject(makePlain())
      gitMenus(app) shouldBe empty

  it should "take the Git menu back when the project closes" in:
    startApp()
    onUi:
      val app = IdeApp.boot()
      app.setProject(makeRepo())
      gitMenus(app) should have length 1
      app.closeProject()
      gitMenus(app) shouldBe empty