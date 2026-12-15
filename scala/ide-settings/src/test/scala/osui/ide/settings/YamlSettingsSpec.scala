package osui.ide.settings

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger

/**
 * The settings store without the boot: the load / fallback / reload paths and
 * the save round trip, driven directly (no timer, no host). The file's
 * modification time is set explicitly, so a reload is deterministic rather
 * than a race against the clock.
 */
class YamlSettingsSpec extends AnyFlatSpec with Matchers:

  private def writeFile(path: Path, content: String, mtimeMs: Long): Unit =
    Files.writeString(path, content, StandardCharsets.UTF_8)
    Files.setLastModifiedTime(path, java.nio.file.attribute.FileTime.fromMillis(mtimeMs))

  "YamlSettings" should "read the values of the file" in:
    val dir = Files.createTempDirectory("aide-settings")
    val file = dir.resolve("settings.yaml")
    writeFile(file, "editor:\n  fontSize: 14\ntheme: dark\n", System.currentTimeMillis())
    val settings = new YamlSettings(file)
    settings.load()
    settings.get("editor.fontSize") shouldBe Some("14")
    settings.get("theme") shouldBe Some("dark")
    settings.get("nope") shouldBe None
    settings.keys should contain allOf ("editor.fontSize", "theme")
    settings.error shouldBe empty

  it should "read a missing file as the empty store, with no error" in:
    val dir = Files.createTempDirectory("aide-settings")
    val settings = new YamlSettings(dir.resolve("settings.yaml"))
    settings.load()
    settings.keys shouldBe empty
    settings.error shouldBe empty

  it should "fall back to the empty store on a corrupt file" in:
    val dir = Files.createTempDirectory("aide-settings")
    val file = dir.resolve("settings.yaml")
    writeFile(file, "this is not a yaml line\n", System.currentTimeMillis())
    val settings = new YamlSettings(file)
    settings.load()
    settings.keys shouldBe empty
    settings.error.exists(_.contains("key: value")) shouldBe true

  it should "fire change subscribers when a reload changes the values" in:
    val dir = Files.createTempDirectory("aide-settings")
    val file = dir.resolve("settings.yaml")
    writeFile(file, "a: one\n", 1000L)
    val settings = new YamlSettings(file)
    settings.load()

    val fired = new AtomicInteger(0)
    settings.onChange(() => fired.incrementAndGet())

    // A reload that changes nothing is silent; one that does, fires.
    settings.check()
    fired.get() shouldBe 0

    writeFile(file, "a: two\n", 2000L)
    settings.check()
    fired.get() shouldBe 1
    settings.get("a") shouldBe Some("two")

    // Removing the subscriber stops the notifications.
    settings.check()
    fired.get() shouldBe 1

  it should "write the values back in the nested form" in:
    val dir = Files.createTempDirectory("aide-settings")
    val file = dir.resolve("settings.yaml")
    writeFile(file, "editor:\n  fontSize: 14\ntheme: dark\n", System.currentTimeMillis())
    val settings = new YamlSettings(file)
    settings.load()

    settings.save() shouldBe true

    // The written file reads back to the same values, nested.
    val reread = new YamlSettings(file)
    reread.load()
    reread.get("editor.fontSize") shouldBe Some("14")
    reread.get("theme") shouldBe Some("dark")
    Files.readString(file) should include("editor:\n  fontSize: 14\n")

  it should "drop a change subscriber" in:
    val dir = Files.createTempDirectory("aide-settings")
    val file = dir.resolve("settings.yaml")
    writeFile(file, "a: one\n", 1000L)
    val settings = new YamlSettings(file)
    settings.load()

    val dropped = new AtomicInteger(0)
    val kept = new AtomicInteger(0)
    val droppedSub = settings.onChange(() => dropped.incrementAndGet())
    settings.onChange(() => kept.incrementAndGet())

    settings.offChange(droppedSub)
    writeFile(file, "a: two\n", 2000L)
    settings.check()

    dropped.get() shouldBe 0
    kept.get() shouldBe 1

  it should "write a value through set, persist it and fire the subscribers" in:
    val dir = Files.createTempDirectory("aide-settings")
    val file = dir.resolve("settings.yaml")
    val settings = new YamlSettings(file)
    settings.load()

    val fired = new AtomicInteger(0)
    settings.onChange(() => fired.incrementAndGet())

    settings.set("theme", "dark")
    settings.get("theme") shouldBe Some("dark")
    fired.get() shouldBe 1

    // The write persisted: a fresh store on the same file reads it back.
    val reread = new YamlSettings(file)
    reread.load()
    reread.get("theme") shouldBe Some("dark")
    reread.error shouldBe empty

    // Writing the value the key already holds changes nothing.
    settings.set("theme", "dark")
    fired.get() shouldBe 1

  it should "keep the value when the write cannot be persisted" in:
    val dir = Files.createTempDirectory("aide-settings")
    // A directory sits where the file would be: the write fails, and the
    // store still carries the value for this session.
    val blocked = Files.createDirectory(dir.resolve("settings.yaml"))
    val settings = new YamlSettings(blocked)

    settings.set("theme", "dark")
    settings.get("theme") shouldBe Some("dark")
    settings.error.isDefined shouldBe true