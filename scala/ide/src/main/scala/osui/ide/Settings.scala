package osui.ide

import osui.common.Subscription

/**
 * The settings service interface — the core's read-only view over the IDE's
 * configuration, with a change subscription.
 *
 * The core ships an in-memory default store ([[MemorySettings]]) so the IDE
 * runs with no settings backend at all; the `ide-settings` plugin replaces it
 * with a YAML-backed implementation (auto-reloaded from
 * `~/.aide/settings.yaml`) by registering itself with the host. Settings are
 * plain string values under dotted keys (`editor.fontSize`); the view is
 * read-only — writing settings is the backend's business, not the IDE's.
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
   * Register a listener fired whenever the store's contents change — a reload
   * of a user-edited file, say. Returns a de-registration token. The listener
   * fires on whichever thread noticed the change; subscribers that touch UI
   * must marshal themselves.
   */
  def onChange(listener: () => Unit): Subscription

  /** Drop a previously registered change listener. */
  def offChange(sub: Subscription): Unit

/**
 * The core's in-memory default settings store: an empty map that nobody can
 * write through the [[Settings]] view. It exists so the IDE boots and runs
 * with no settings backend — every `get` answers `None` — and so the
 * `ide-settings` plugin has something to replace. A plugin that wants values
 * before the YAML backend registers can still be served by registering its own
 * [[Settings]] with the host.
 */
final class MemorySettings extends Settings:
  override def get(key: String): Option[String] = None
  override def keys: Set[String] = Set.empty

  // Change subscription: the in-memory store never changes on its own, but the
  // contract is honoured so listeners can be registered and dropped safely.
  override def onChange(listener: () => Unit): Subscription = Subscription(0L)
  override def offChange(sub: Subscription): Unit = ()