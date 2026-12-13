package osui.ide

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import osui.common.KeyEvent
import osui.common.KeyModifiers

/**
 * The command registry and the key-binding parser, exercised as plain logic:
 * specs parse and canonicalise, the registry registers / binds / resets /
 * dispatches, and the three binding layers (defaults, plugin bindings, keys
 * table overrides) keep their precedence across reloads. No native UI is
 * involved — menu items are never attached — so the suite needs no event
 * loop and no UI thread.
 */
class CommandRegistrySpec extends AnyFlatSpec with Matchers:

  // --- KeyBinding parsing ---------------------------------------------------

  "KeyBinding.parse" should "parse a plain character" in:
    val kb = KeyBinding.parse("q")
    kb shouldBe defined
    kb.get.modifiers shouldBe 0
    kb.get.chars shouldBe "q"
    kb.get.spec shouldBe "q"

  it should "canonicalise the modifier order of a spec" in:
    val kb = KeyBinding.parse("shift+cmd+f").get
    kb.modifiers shouldBe (KeyModifiers.Shift | KeyModifiers.Meta)
    kb.chars shouldBe "f"
    // The canonical form orders the modifiers alt, cmd, ctrl, shift.
    kb.spec shouldBe "cmd+shift+f"

  it should "parse named keys" in:
    KeyBinding.parse("ctrl+space").get shouldBe KeyBinding(KeyModifiers.Control, " ")
    KeyBinding.parse("cmd+enter").get shouldBe KeyBinding(KeyModifiers.Meta, "\r")
    KeyBinding.parse("alt+tab").get shouldBe KeyBinding(KeyModifiers.Alt, "\t")

  it should "accept the modifier aliases" in:
    KeyBinding.parse("option+w").get.modifiers shouldBe KeyModifiers.Alt
    KeyBinding.parse("command+w").get.modifiers shouldBe KeyModifiers.Meta
    KeyBinding.parse("control+w").get.modifiers shouldBe KeyModifiers.Control

  it should "lower-case the characters of a spec" in:
    KeyBinding.parse("CMD+O").get.spec shouldBe "cmd+o"

  it should "reject malformed specs" in:
    KeyBinding.parse("") shouldBe empty
    KeyBinding.parse("   ") shouldBe empty
    KeyBinding.parse("cmd+") shouldBe empty
    KeyBinding.parse("cmd+shift+xy") shouldBe empty
    KeyBinding.parse("bogus+w") shouldBe empty

  // --- KeyBinding from key events --------------------------------------------

  "KeyBinding.fromKeyEvent" should "map a key event onto its binding" in:
    val e = KeyEvent(0L, "f", 3, KeyModifiers.Meta | KeyModifiers.Shift)
    KeyBinding.fromKeyEvent(e) shouldBe
      Some(KeyBinding(KeyModifiers.Meta | KeyModifiers.Shift, "f"))

  it should "ignore events that produce no single character" in:
    KeyBinding.fromKeyEvent(KeyEvent(0L, "", 36, 0)) shouldBe empty
    KeyBinding.fromKeyEvent(KeyEvent(0L, "ab", 0, 0)) shouldBe empty
    KeyBinding.fromKeyEvent(KeyEvent(0L, null, 0, 0)) shouldBe empty

  // --- the registry -------------------------------------------------------------

  "CommandRegistry" should "register and run commands" in:
    val reg = new CommandRegistry()
    var hits = 0
    reg.register("test.cmd", () => hits += 1)
    reg.hasCommand("test.cmd") shouldBe true
    reg.commandIds shouldBe Seq("test.cmd")
    reg.run("test.cmd") shouldBe true
    hits shouldBe 1
    reg.run("unknown") shouldBe false

  it should "apply defaults and bind on top of them" in:
    val reg = new CommandRegistry()
    reg.setDefaults(Map("file.open" -> "cmd+o"))
    reg.bindingOf("file.open") shouldBe Some(KeyBinding(KeyModifiers.Meta, "o"))

    reg.bind("file.open", "cmd+alt+o") shouldBe true
    reg.bindingOf("file.open") shouldBe
      Some(KeyBinding(KeyModifiers.Meta | KeyModifiers.Alt, "o"))

    // A malformed spec changes nothing.
    reg.bind("file.open", "nonsense") shouldBe false
    reg.bindingOf("file.open") shouldBe
      Some(KeyBinding(KeyModifiers.Meta | KeyModifiers.Alt, "o"))

  it should "keep defaults, plugin bindings and overrides apart on reload" in:
    val reg = new CommandRegistry()
    reg.setDefaults(Map("a" -> "cmd+a", "b" -> "cmd+b"))
    reg.bind("c", "cmd+c") // a plugin-registered binding

    reg.applyBindings(Map("a" -> "cmd+shift+a"))
    // The keys-table override wins over the default...
    reg.bindingOf("a") shouldBe Some(KeyBinding(KeyModifiers.Meta | KeyModifiers.Shift, "a"))
    // ...an untouched default survives...
    reg.bindingOf("b") shouldBe Some(KeyBinding(KeyModifiers.Meta, "b"))
    // ...and so does the plugin binding the table does not mention.
    reg.bindingOf("c") shouldBe Some(KeyBinding(KeyModifiers.Meta, "c"))

  it should "let a keys-table override beat a plugin binding" in:
    val reg = new CommandRegistry()
    reg.setDefaults(Map("a" -> "cmd+a"))
    reg.bind("c", "cmd+c")
    reg.applyBindings(Map("c" -> "cmd+alt+c"))
    reg.bindingOf("c") shouldBe Some(KeyBinding(KeyModifiers.Meta | KeyModifiers.Alt, "c"))

  it should "drop overrides back to the defaults and plugin bindings" in:
    val reg = new CommandRegistry()
    reg.setDefaults(Map("a" -> "cmd+a"))
    reg.bind("c", "cmd+c")
    reg.applyBindings(Map("a" -> "cmd+shift+a", "c" -> "cmd+alt+c"))
    reg.clearBindings()
    reg.bindingOf("a") shouldBe Some(KeyBinding(KeyModifiers.Meta, "a"))
    reg.bindingOf("c") shouldBe Some(KeyBinding(KeyModifiers.Meta, "c"))

  it should "dispatch key events to the bound command" in:
    val reg = new CommandRegistry()
    var hits = 0
    reg.register("editor.complete", () => hits += 1)
    reg.setDefaults(Map("editor.complete" -> "ctrl+space"))

    reg.keyDispatch(KeyEvent(0L, " ", 49, KeyModifiers.Control)) shouldBe true
    hits shouldBe 1

    // An unbound key dispatches nothing.
    reg.keyDispatch(KeyEvent(0L, "x", 7, 0)) shouldBe false
    hits shouldBe 1

  it should "stop dispatching the old spec of a rebinding" in:
    val reg = new CommandRegistry()
    var hits = 0
    reg.register("editor.complete", () => hits += 1)
    reg.setDefaults(Map("editor.complete" -> "ctrl+space"))
    reg.bind("editor.complete", "cmd+e")

    reg.keyDispatch(KeyEvent(0L, " ", 49, KeyModifiers.Control)) shouldBe false
    reg.keyDispatch(KeyEvent(0L, "e", 8, KeyModifiers.Meta)) shouldBe true
    hits shouldBe 1

  it should "not dispatch to a command without a handler" in:
    val reg = new CommandRegistry()
    // Bound (so the spec index knows it) but never registered.
    reg.setDefaults(Map("edit.cut" -> "cmd+x"))
    reg.keyDispatch(KeyEvent(0L, "x", 7, KeyModifiers.Meta)) shouldBe false