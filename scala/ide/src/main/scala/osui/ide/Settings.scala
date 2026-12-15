package osui.ide

import osui.common.Subscription

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import scala.util.control.NonFatal

/**
 * The settings service interface — the IDE's view over its configuration:
 * read the values, write one through [[set]], and subscribe to the changes.
 *
 * The core ships an in-memory default store ([[MemorySettings]]) so the IDE
 * runs with no settings backend at all; the `ide-settings` plugin replaces it
 * with a YAML-backed implementation (auto-reloaded from
 * `~/.aide/settings.yaml`) by registering itself with the host. Settings are
 * plain string values under dotted keys (`editor.fontSize`, `theme`).
 */
trait Settings:
  /**
   * The value stored under `key`, or `None` when the key is absent. Keys are
   * dotted paths (`editor.fontSize`); a backend may flatten nested documents
   * onto them.
   */
  def get(key: String): Option[String]

  /** Every key the store currently knows, for inspection and reload reports. */
  def keys: Set[String]

  /**
   * Write `value` under `key`, persisting it when the backend stores values
   * outside memory, and fire the change listeners on this thread. Writing the
   * value the key already holds changes nothing: no write, no fire. The
   * listeners fire on the writing thread — subscribers that touch UI marshal
   * themselves, as with [[onChange]].
   */
  def set(key: String, value: String): Unit

  /**
   * Register a listener fired whenever the store's contents change — a reload
   * of a user-edited file or a [[set]] write, say. Returns a de-registration
   * token. The listener fires on whichever thread noticed the change;
   * subscribers that touch UI must marshal themselves.
   */
  def onChange(listener: () => Unit): Subscription

  /** Drop a previously registered change listener. */
  def offChange(sub: Subscription): Unit

/**
 * The core's in-memory default settings store: values held in a map,
 * writable through [[set]] but persisted nowhere. It exists so the IDE boots
 * and runs with no settings backend — every `get` answers `None` until
 * something is written — and so the `ide-settings` plugin has something to
 * replace. A plugin that wants values before the YAML backend registers can
 * still be served by registering its own [[Settings]] with the host.
 */
final class MemorySettings extends Settings:
  private var values: Map[String, String] = Map.empty

  // Change subscribers keyed by handle: a write fires them, so a theme picked
  // from the menu re-skins the IDE even with no backend registered.
  private val listeners = new ConcurrentHashMap[Long, () => Unit]()
  private val subCounter = new AtomicLong(0L)

  override def get(key: String): Option[String] = synchronized(values.get(key))
  override def keys: Set[String] = synchronized(values.keySet)

  override def set(key: String, value: String): Unit = synchronized:
    if values.get(key) != Some(value) then
      values = values.updated(key, value)
      fireListeners()

  override def onChange(listener: () => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    sub

  override def offChange(sub: Subscription): Unit =
    if sub != null then listeners.remove(sub.handle)

  // A subscriber's failure is not the store's.
  private def fireListeners(): Unit =
    val it = listeners.values().iterator()
    while it.hasNext do
      val listener = it.next()
      try listener()
      catch
        case t if NonFatal(t) => ()