package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/**
 * The in-memory settings store: the read paths answer from an empty map until
 * something is written, and a [[Settings.set]] write updates the store and
 * fires the change subscribers — silently when the value does not move, and
 * not at all once the subscriber is dropped. No native UI is involved.
 */
class SettingsSpec extends AnyFlatSpec with Matchers:

  "MemorySettings" should "start empty" in:
    val settings = new MemorySettings
    settings.get("theme") shouldBe None
    settings.keys shouldBe empty

  it should "write a value through set and fire the subscribers" in:
    val settings = new MemorySettings
    var fired = 0
    settings.onChange(() => fired += 1)

    settings.set("theme", "dark")
    settings.get("theme") shouldBe Some("dark")
    settings.keys should contain("theme")
    fired shouldBe 1

  it should "stay silent when the written value does not move" in:
    val settings = new MemorySettings
    var fired = 0
    settings.onChange(() => fired += 1)

    settings.set("theme", "dark")
    settings.set("theme", "dark")
    fired shouldBe 1

  it should "stop firing once the subscriber is dropped" in:
    val settings = new MemorySettings
    var fired = 0
    val sub = settings.onChange(() => fired += 1)

    settings.set("theme", "dark")
    settings.offChange(sub)
    settings.set("theme", "light")
    fired shouldBe 1
    settings.get("theme") shouldBe Some("light")