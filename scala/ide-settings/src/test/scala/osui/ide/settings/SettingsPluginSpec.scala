package osui.ide.settings

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.ide.IdeApp
import osui.ui.Ui

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/**
 * The settings plugin against a real boot: discovered through the service
 * file, registered as the host's settings backend, and watching both files —
 * an edit to `settings.yaml` or `keys.yaml` applies without a restart, while
 * missing or corrupt files fall back to the defaults instead of crashing.
 *
 * Every test points `aide.settings.dir` at a fresh temp directory before
 * booting, so the real `~/.aide` is never touched; the poll interval is
 * shortened the same way. AppKit is not thread-safe, so every native call is
 * pinned onto one dedicated UI thread, as the host's own spec does.
 */
class SettingsPluginSpec extends AnyFlatSpec with Matchers:

  // One persistent UI thread for the whole suite.
  private val ui = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory:
    def newThread(r: Runnable): Thread =
      val t = new Thread(r, "aide-settings-test-ui")
      t.setDaemon(true)
      t
  )

  private def onUi[T](body: => T): T =
    val result = new AtomicReference[Any](null)
    val error = new AtomicReference[Throwable](null)
    val latch = new java.util.concurrent.CountDownLatch(1)
    val task = new Runnable:
      def run(): Unit =
        try result.set(body)
        catch
          case t if NonFatal(t) => error.set(t)
        finally latch.countDown()
    ui.submit(task)
    if !latch.await(30, java.util.concurrent.TimeUnit.SECONDS) then
      throw new AssertionError("Timed out waiting for UI thread task")
    val e = error.get()
    if e != null then throw new RuntimeException(e)
    result.get().asInstanceOf[T]

  /** Boots the shared NSApplication exactly once per JVM. */
  private def startApp(): Unit = onUi(Ui.start())

  /** A fresh temp directory, pointed at by the settings system properties. */
  private def freshDir(): Path =
    val dir = Files.createTempDirectory("aide-settings-plugin")
    System.setProperty("aide.settings.dir", dir.toString)
    System.setProperty("aide.settings.poll", "100")
    dir

  /** Wait until `cond` holds, up to `timeoutMs`; fail the test when it never does. */
  private def waitFor(what: String, timeoutMs: Long = 8000)(cond: => Boolean): Unit =
    val deadline = System.currentTimeMillis() + timeoutMs
    while !cond && System.currentTimeMillis() < deadline do Thread.sleep(50)
    withClue(what) { cond shouldBe true }

  private def writeFile(path: Path, content: String, mtimeMs: Long): Unit =
    Files.writeString(path, content, StandardCharsets.UTF_8)
    Files.setLastModifiedTime(path, java.nio.file.attribute.FileTime.fromMillis(mtimeMs))

  "SettingsPlugin" should "boot as the host's settings backend" in:
    startApp()
    val dir = freshDir()
    writeFile(dir.resolve("settings.yaml"), "editor:\n  fontSize: 14\ntheme: dark\n",
      System.currentTimeMillis())
    onUi:
      val app = IdeApp.boot()
      app.settings shouldBe a [YamlSettings]
      app.settings.get("editor.fontSize") shouldBe Some("14")
      app.settings.keys should contain("theme")
      // The core menus are still there: the plugin loaded without breaking boot.
      app.menuBar.menus.map(_.title) should contain allOf ("File", "Edit")

  it should "boot with the defaults when no files exist" in:
    startApp()
    freshDir()
    onUi:
      val app = IdeApp.boot()
      app.settings.keys shouldBe empty
      // The default bindings survive: nothing overrode them.
      app.commands.bindingOf("file.open").map(_.spec) shouldBe Some("cmd+o")

  it should "fall back to the defaults on a corrupt settings.yaml" in:
    startApp()
    val dir = freshDir()
    writeFile(dir.resolve("settings.yaml"), "not a yaml line\n", System.currentTimeMillis())
    onUi:
      val app = IdeApp.boot()
      app.settings.keys shouldBe empty
      app.commands.bindingOf("file.open") shouldBe defined

  it should "apply keys.yaml overrides on top of the defaults" in:
    startApp()
    val dir = freshDir()
    writeFile(
      dir.resolve("keys.yaml"),
      "file.new: cmd+shift+n\nfile.open: cmd+o\n",
      System.currentTimeMillis()
    )
    onUi:
      val app = IdeApp.boot()
      app.commands.bindingOf("file.new").map(_.spec) shouldBe Some("cmd+shift+n")
      app.commands.bindingOf("file.open").map(_.spec) shouldBe Some("cmd+o")
      // A command the table does not mention keeps its default.
      app.commands.bindingOf("app.quit").map(_.spec) shouldBe Some("cmd+q")

  it should "skip a malformed binding spec, keeping the default" in:
    startApp()
    val dir = freshDir()
    writeFile(dir.resolve("keys.yaml"), "file.open: cmd+bogus+o\n", System.currentTimeMillis())
    onUi:
      val app = IdeApp.boot()
      app.commands.bindingOf("file.open").map(_.spec) shouldBe Some("cmd+o")

  it should "reload settings.yaml when the file changes" in:
    startApp()
    val dir = freshDir()
    val file = dir.resolve("settings.yaml")
    writeFile(file, "theme: dark\n", 1000L)
    val app = onUi(IdeApp.boot())
    app.settings.get("theme") shouldBe Some("dark")

    // An edit with a newer modification time: the poll must pick it up.
    writeFile(file, "theme: light\n", 2000L)
    waitFor("theme reloaded") { app.settings.get("theme") contains "light" }

  it should "reload keys.yaml when the file changes" in:
    startApp()
    val dir = freshDir()
    val file = dir.resolve("keys.yaml")
    writeFile(file, "file.new: cmd+shift+n\n", 1000L)
    val app = onUi(IdeApp.boot())
    app.commands.bindingOf("file.new").map(_.spec) shouldBe Some("cmd+shift+n")

    writeFile(file, "file.new: cmd+alt+n\n", 2000L)
    waitFor("file.new rebound") {
      // The registry reports the canonical spec form — modifiers in the
      // fixed order alt, cmd, ctrl, shift — so `cmd+alt+n` reads back as
      // `alt+cmd+n`.
      app.commands.bindingOf("file.new").map(_.spec) contains "alt+cmd+n"
    }

  it should "fall back to the defaults when the keys file is removed" in:
    startApp()
    val dir = freshDir()
    val file = dir.resolve("keys.yaml")
    writeFile(file, "file.new: cmd+shift+n\n", 1000L)
    val app = onUi(IdeApp.boot())
    app.commands.bindingOf("file.new").map(_.spec) shouldBe Some("cmd+shift+n")

    // The keys file vanishes: the store's next check finds no modification
    // time, reads the missing file as the empty table, and the defaults come
    // back — a removed file must not strand a stale binding.
    Files.delete(file)
    waitFor("defaults restored") {
      // file.new's own default is cmd+n — the stale override is gone.
      app.commands.bindingOf("file.new").map(_.spec) contains "cmd+n"
    }

  "SettingsPlugin themes" should "register the theme store, listing the built-ins" in:
    startApp()
    freshDir()
    onUi:
      val app = IdeApp.boot()
      // No theme files of its own: the built-ins are what the host lists, and
      // with no `theme` key the system theme is the one in force.
      app.themes.map(_.id) shouldBe Seq("system", "light", "dark")
      app.activeTheme.id shouldBe "system"

  it should "discover user theme files on boot" in:
    startApp()
    val dir = freshDir()
    val themes = dir.resolve("themes")
    Files.createDirectories(themes)
    writeFile(
      themes.resolve("ocean.yaml"),
      "displayName: Ocean\nappearance: dark\n",
      System.currentTimeMillis()
    )
    onUi:
      val app = IdeApp.boot()
      app.themes.map(_.id) should contain("ocean")
      app.themes.find(_.id == "ocean").map(_.displayName) shouldBe Some("Ocean")

  it should "resolve the active theme from the theme settings key" in:
    startApp()
    val dir = freshDir()
    writeFile(dir.resolve("settings.yaml"), "theme: dark\n", System.currentTimeMillis())
    onUi:
      val app = IdeApp.boot()
      app.activeTheme.id shouldBe "dark"