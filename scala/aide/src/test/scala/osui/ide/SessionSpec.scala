package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.ui.Ui

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * The session against a real native toolkit: the open project is remembered in
 * a file under the settings directory (the same `aide.settings.dir` override
 * the other specs use, so the real `~/.aide` is never touched), the boot opens
 * the command-line project over the remembered one, a project that no longer
 * exists is forgotten, and a started session remembers every project it opens.
 *
 * AppKit is not thread-safe, so every native call is pinned onto one dedicated
 * UI thread, as the host's own spec does. The pure file operations (save /
 * load / clear) need no boot; the ones that open a project do.
 */
class SessionSpec extends AnyFlatSpec with Matchers:

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-session-test-ui")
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

  /** Point the session at a fresh temp directory, so the real home is untouched. */
  private def freshSettingsDir(): Path =
    val dir = Files.createTempDirectory("aide-session-settings")
    System.setProperty("aide.settings.dir", dir.toString)
    dir

  "Session" should "remember and forget the open project" in:
    val dir = freshSettingsDir()
    // Nothing remembered yet, and no file on disk.
    Session.load() shouldBe empty
    Files.exists(Session.file) shouldBe false

    // Remember a project…
    val proj = Files.createTempDirectory("aide-session-proj")
    Session.save(proj)
    Session.load() shouldBe Some(proj)
    Files.exists(Session.file) shouldBe true
    Files.readString(Session.file, StandardCharsets.UTF_8) shouldBe proj.toString

    // …and forget it again.
    Session.clear()
    Session.load() shouldBe empty
    Files.exists(Session.file) shouldBe false

  it should "forget a project that no longer exists" in:
    freshSettingsDir()
    val proj = Files.createTempDirectory("aide-session-stale")
    Session.save(proj)
    Session.load() shouldBe Some(proj)

    // The directory goes away: a stale file remembers nothing, never throws.
    Files.delete(proj)
    Session.load() shouldBe empty

  it should "open the command-line project over the remembered one" in:
    startApp()
    onUi:
      freshSettingsDir()
      val app = IdeApp.boot()

      val remembered = Files.createTempDirectory("aide-session-remembered")
      Session.save(remembered)
      // With nothing on the command line the remembered project is the boot's.
      Session.initialProject(app, Seq.empty) shouldBe Some(remembered)

      // A command-line directory wins over it.
      val fromCmd = Files.createTempDirectory("aide-session-cmdline")
      Session.initialProject(app, Seq(fromCmd.toString)) shouldBe Some(fromCmd)

  it should "pass over a command-line argument that is not a directory" in:
    startApp()
    onUi:
      val dir = freshSettingsDir()
      val app = IdeApp.boot()

      // An argument that names a file, not a directory, is reported and passed
      // over — never fatal — and falls back to the remembered project (none).
      val notADir = dir.resolve("a-file.txt")
      Files.writeString(notADir, "not a directory", StandardCharsets.UTF_8)
      Session.initialProject(app, Seq(notADir.toString)) shouldBe empty

  it should "open the initial project and remember it on start" in:
    startApp()
    onUi:
      freshSettingsDir()
      val app = IdeApp.boot()

      val proj = Files.createTempDirectory("aide-session-start")
      Session.start(app, Seq(proj.toString))

      // The project is open…
      app.project shouldBe Some(proj)
      // …and remembered, so the next boot would reopen it.
      Session.load() shouldBe Some(proj)

  it should "remember nothing when no project is open at start" in:
    startApp()
    onUi:
      freshSettingsDir()
      val app = IdeApp.boot()

      // No command line and nothing remembered: no project opens, and no
      // session file is written.
      Session.start(app, Seq.empty)
      app.project shouldBe empty
      Files.exists(Session.file) shouldBe false
