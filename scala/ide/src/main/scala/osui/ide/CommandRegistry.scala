package osui.ide

import osui.common.KeyEvent
import osui.common.KeyModifiers
import osui.ui.MenuItem

import scala.collection.mutable

/**
 * A parsed key binding: the modifier bits held and the characters typed with
 * them, in the same shape a [[osui.ui.MenuItem]]'s key equivalent and a
 * [[KeyEvent]] carry. The canonical `spec` form (`cmd+shift+f`) is what the
 * keys table and the default table are written in.
 */
final case class KeyBinding(modifiers: Int, chars: String):
  /**
   * The canonical spec form: modifier names in a fixed order (alt, cmd, ctrl,
   * shift) joined by `+`, then the characters. Two specs that mean the same
   * binding have the same canonical form, which is what the registry indexes
   * on.
   */
  def spec: String =
    val mods = scala.collection.mutable.ArrayBuffer.empty[String]
    if (modifiers & KeyModifiers.Alt) != 0 then mods += "alt"
    if (modifiers & KeyModifiers.Meta) != 0 then mods += "cmd"
    if (modifiers & KeyModifiers.Control) != 0 then mods += "ctrl"
    if (modifiers & KeyModifiers.Shift) != 0 then mods += "shift"
    (mods.toSeq :+ chars).mkString("+")

object KeyBinding:
  /** The modifier tokens a spec may use, mapped onto [[KeyModifiers]] bits. */
  private val modifierTokens: Map[String, Int] = Map(
    "alt" -> KeyModifiers.Alt,
    "option" -> KeyModifiers.Alt,
    "opt" -> KeyModifiers.Alt,
    "cmd" -> KeyModifiers.Meta,
    "command" -> KeyModifiers.Meta,
    "meta" -> KeyModifiers.Meta,
    "super" -> KeyModifiers.Meta,
    "ctrl" -> KeyModifiers.Control,
    "control" -> KeyModifiers.Control,
    "shift" -> KeyModifiers.Shift
  )

  /** Named keys a spec may use in place of a single character. */
  private val specialChars: Map[String, String] = Map(
    "space" -> " ",
    "enter" -> "\r",
    "return" -> "\r",
    "tab" -> "\t"
  )

  /**
   * Parse a binding spec — `cmd+shift+f`, `ctrl+space`, `q` — into a
   * [[KeyBinding]], or `None` when the spec is malformed (unknown modifier,
   * multi-character key that is not a named key).
   */
  def parse(spec: String): Option[KeyBinding] =
    val trimmed = spec.trim
    if trimmed.isEmpty then None
    else
      val tokens = trimmed.split("""\+""").toSeq.map(_.trim).filter(_.nonEmpty)
      tokens match
        case Seq() => None
        case Seq(one) => charOf(one).map(c => KeyBinding(0, c))
        case many =>
          val (modTokens, charToken) = (many.init, many.last)
          val mods = modTokens.map(t => modifierTokens.get(t.toLowerCase))
          val char = charOf(charToken)
          if mods.contains(None) || char.isEmpty then None
          else Some(KeyBinding(mods.flatten.sum, char.get))

  /**
   * The binding a key event carries, in the same canonical form — the
   * characters lowercased (a spec is written lowercase, while the event
   * reports the shifted character), or `None` when the key produces no
   * single character (arrows, function keys, …).
   */
  def fromKeyEvent(e: KeyEvent): Option[KeyBinding] =
    if e.key == null || e.key.length != 1 then None
    else
      var bits = 0
      if (e.modifiers & KeyModifiers.Shift) != 0 then bits |= KeyModifiers.Shift
      if (e.modifiers & KeyModifiers.Control) != 0 then bits |= KeyModifiers.Control
      if (e.modifiers & KeyModifiers.Alt) != 0 then bits |= KeyModifiers.Alt
      if (e.modifiers & KeyModifiers.Meta) != 0 then bits |= KeyModifiers.Meta
      Some(KeyBinding(bits, e.key.toLowerCase))

  /** The characters a spec token stands for: a named key or one character. */
  private def charOf(token: String): Option[String] =
    specialChars
      .get(token.toLowerCase)
      .orElse(if token.length == 1 then Some(token.toLowerCase) else None)

/**
 * The command registry: commands by id, their menu items (so a binding can
 * set the item's key equivalent), their default bindings and the bindings
 * currently in force.
 *
 * Two dispatch paths share one table:
 *   - the menu path — a bound command's menu item carries the key equivalent,
 *     so AppKit routes the shortcut itself;
 *   - the editor path — [[keyDispatch]] matches a text area's key events
 *     against the bindings, for commands with no menu item.
 *
 * The `ide-settings` plugin loads `keys.yaml` into [[applyBindings]]: every
 * binding resets to its default first, then the table is applied on top, so a
 * reload can neither lose the defaults nor keep a stale override. Bindings a
 * plugin registers through [[bind]] sit between the two: a keys-table override
 * beats them, but a reload that does not mention them keeps them.
 *
 * Threading: the registry is touched from more than one thread — the UI thread
 * dispatches keys and drives menu items, while the settings plugin's reload
 * timer re-applies the keys table from its own thread. Every method is
 * `synchronized`, so the two can never interleave a half-updated table; the
 * monitor is reentrant, so a command handler that calls back into the registry
 * (dispatching another command, say) is safe on the same thread.
 */
final class CommandRegistry:
  /** Command id → handler. Insertion-ordered so reports are stable. */
  private val handlers = mutable.LinkedHashMap.empty[String, () => Unit]

  /** Command id → the menu item whose key equivalent the binding drives. */
  private val items = mutable.HashMap.empty[String, MenuItem]

  /** The built-in defaults, applied by [[setDefaults]] / [[applyBindings]]. */
  private var defaults: Map[String, String] = Map.empty

  /** Bindings plugins registered through [[bind]]; reloads keep them. */
  private val programmatic = mutable.HashMap.empty[String, KeyBinding]

  /** Command id → binding in force. */
  private val bindings = mutable.HashMap.empty[String, KeyBinding]

  /** Canonical spec → command id, rebuilt whenever the bindings change. */
  private val bySpec = mutable.HashMap.empty[String, String]

  /** Register the handler run when `id` is invoked. */
  def register(id: String, handler: () => Unit): Unit = synchronized:
    handlers.update(id, handler)

  /** Whether a command is registered under `id`. */
  def hasCommand(id: String): Boolean = synchronized(handlers.contains(id))

  /** The registered command ids, in registration order. */
  def commandIds: Seq[String] = synchronized(handlers.keys.toSeq)

  /**
   * Attach `item` to command `id`: the binding in force (if any) is pushed
   * onto the item as its key equivalent, and later rebindings follow. An item
   * carrying a standard action needs no handler of its own — AppKit routes the
   * shortcut through the responder chain.
   */
  def attachMenuItem(id: String, item: MenuItem): Unit = synchronized:
    items.update(id, item)
    bindings.get(id).foreach(kb => item.setKeyEquivalent(kb.chars, kb.modifiers))

  /**
   * Install the built-in default bindings and apply them. Called once by the
   * core before any menu is bound; [[applyBindings]] re-applies them on every
   * later reload.
   */
  def setDefaults(defaultBindings: Map[String, String]): Unit = synchronized:
    defaults = defaultBindings
    applyBindings(Map.empty)

  /**
   * Bind `id` to `spec`, pushing the key equivalent onto the command's menu
   * item when it has one. Returns `false` — with nothing changed — when the
   * spec is malformed.
   */
  def bind(id: String, spec: String): Boolean = synchronized:
    KeyBinding.parse(spec) match
      case Some(kb) =>
        programmatic.update(id, kb)
        bindings.update(id, kb)
        items.get(id).foreach(item => item.setKeyEquivalent(kb.chars, kb.modifiers))
        rebuildSpecIndex()
        true
      case None => false

  /**
   * Reset every binding, then rebuild the table in force: the defaults first,
   * the plugin-registered bindings on top of them, then `overrides` (the keys
   * table) last — so a reload keeps the defaults and the plugin bindings
   * unless `overrides` mentions them. A key in `overrides` that is not a
   * command is ignored; a malformed spec is skipped.
   */
  def applyBindings(overrides: Map[String, String]): Unit = synchronized:
    bindings.clear()
    defaults.foreach((id, spec) =>
      KeyBinding.parse(spec).foreach(kb => bindings.update(id, kb))
    )
    programmatic.foreach((id, kb) => bindings.update(id, kb))
    overrides.foreach((id, spec) =>
      KeyBinding.parse(spec).foreach(kb => bindings.update(id, kb))
    )
    // Push the key equivalents onto every attached menu item.
    items.foreach((id, item) =>
      bindings.get(id).foreach(kb => item.setKeyEquivalent(kb.chars, kb.modifiers))
    )
    rebuildSpecIndex()

  /** Drop every override, back to the defaults and plugin bindings. */
  def clearBindings(): Unit = applyBindings(Map.empty)

  /** The binding in force for `id`, if any. */
  def bindingOf(id: String): Option[KeyBinding] = synchronized(bindings.get(id))

  /** Every binding in force, by command id. */
  def allBindings: Map[String, KeyBinding] = synchronized(bindings.toMap)

  /**
   * Run the command registered under `id`; `false` when no handler is
   * registered (a menu-item-only command, or an unknown id). The handler runs
   * outside the lock: it may block (a modal confirmation, say) or call back
   * into the registry, and neither may hold up the reload timer.
   */
  def run(id: String): Boolean =
    val handler = synchronized(handlers.get(id))
    handler match
      case Some(h) =>
        h()
        true
      case None => false

  /**
   * Dispatch a key event: run the command bound to the event's characters and
   * modifiers, and report whether one ran. This is the editor path — the menu
   * path never reaches here, because AppKit consumes a menu item's key
   * equivalent before the key event is delivered. As in [[run]], the handler
   * runs outside the lock.
   */
  def keyDispatch(e: KeyEvent): Boolean =
    val handler = synchronized:
      KeyBinding
        .fromKeyEvent(e)
        .flatMap(kb => bySpec.get(kb.spec))
        .flatMap(id => handlers.get(id))
    handler match
      case Some(h) =>
        h()
        true
      case None => false

  private def rebuildSpecIndex(): Unit = synchronized:
    bySpec.clear()
    bindings.foreach((id, kb) => bySpec.update(kb.spec, id))