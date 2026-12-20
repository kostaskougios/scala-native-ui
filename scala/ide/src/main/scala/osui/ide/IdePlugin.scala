package osui.ide

/**
 * The plugin service interface — one implementation per plugin module,
 * discovered at boot with `java.util.ServiceLoader` from
 * `META-INF/services/osui.ide.IdePlugin`. The core never depends on a plugin:
 * a plugin module is just a classpath entry whose service file names its
 * `IdePlugin` implementation.
 *
 * A plugin is loaded once, in classpath order, right after the core has built
 * its menus, commands, Output and Problems panels — so `onLoad` can already
 * contribute menus, register editors, dock panels and react to the open
 * project. A plugin that throws on load is reported to Output and Problems
 * and skipped; the IDE carries on without it.
 */
trait IdePlugin:
  /** Stable identifier for the plugin, unique across the loaded set. */
  def id: String

  /** Human-readable name, shown in reports about the plugin. */
  def name: String

  /**
   * Called once at boot, with the host facade the plugin uses to contribute
   * to the IDE. Throwing here is non-fatal: the error is reported and the
   * plugin is skipped.
   */
  def onLoad(host: IdeHost): Unit

  /**
   * Called once at shutdown, in reverse load order, so a plugin can release
   * what it took (timers, menus, listeners). Throwing here is likewise
   * non-fatal.
   */
  def onUnload(): Unit = {}
