package osui.ide.settings

import osui.common.UiTimer
import osui.ide.CommandRegistry
import osui.ui.Timer

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import scala.util.control.NonFatal

/**
 * The keys table: `keys.yaml`, the file that rebinds the IDE's commands,
 * loaded into the core's [[CommandRegistry]] and kept in step with the file
 * while the IDE runs.
 *
 * The file maps command ids to binding specs (`file.new: cmd+shift+n`); the
 * same [[Yaml]] subset reads it, nested or flat. Every load resets the
 * registry to its defaults first and applies the table on top
 * ([[CommandRegistry.applyBindings]]), so a reload can neither lose the
 * defaults nor keep a stale override, and a malformed spec is skipped by the
 * registry rather than failing the load.
 *
 * Like the settings store, the file is watched with a [[UiTimer]] poll: an
 * edit applies without a restart. A missing file leaves the defaults in
 * force; one that cannot be parsed falls back to the defaults and keeps the
 * reason in [[error]] — neither ever throws at the IDE.
 *
 * @param file the `keys.yaml` to read and watch
 * @param registry the command registry the table is applied to
 * @param pollMs how often the modification time is checked
 */
final class KeysStore(val file: Path, val registry: CommandRegistry, val pollMs: Int = 1000):

  /** Guards the store's mutable state. */
  private val lock = new Object

  private var bindings: Map[String, String] = Map.empty
  private var loadError: Option[String] = None
  private var lastMtime: Option[Long] = None

  private var timer: Option[UiTimer] = None

  /** The reason the last read fell back to the defaults, when it did. */
  def error: Option[String] = synchronized(loadError)

  /** The table the last successful read applied, by command id. */
  def applied: Map[String, String] = synchronized(bindings)

  /**
   * Read the file and apply it to the registry. A missing file applies the
   * empty table (the defaults survive); a file that cannot be read or parsed
   * does the same and keeps the reason in [[error]].
   */
  def load(): Unit =
    val (next, nextError, mtime) =
      try
        if !Files.exists(file) then (Map.empty[String, String], None, None)
        else
          val parsed = Yaml.parse(Files.readString(file, StandardCharsets.UTF_8))
          (parsed, None, Some(currentMtime()))
      catch
        case t if NonFatal(t) => (Map.empty[String, String], Some(describe(t)), None)
    synchronized:
      bindings = next
      loadError = nextError
      lastMtime = mtime
    // The registry owns the reset-and-apply; its own lock guards the table.
    registry.applyBindings(next)

  /**
   * Write the current table back to the file and return whether it succeeded.
   * Nothing in the IDE writes the keys file yet — it is here so a future
   * "rebind" flow has the writer, and so the round trip is testable.
   */
  def save(): Boolean = synchronized:
    try
      Files.writeString(file, Yaml.dump(bindings), StandardCharsets.UTF_8)
      lastMtime = Some(currentMtime())
      true
    catch
      case t if NonFatal(t) =>
        loadError = Some(describe(t))
        false

  // --- the watch --------------------------------------------------------------------

  /** Start watching the file; a no-op when already running. */
  def start(): Unit = synchronized:
    val fresh = timer.isEmpty
    val t = timer.getOrElse:
      val created = Timer.create(math.max(50, pollMs))
      timer = Some(created)
      created
    if fresh then t.onTick(_ => check())
    t.start()

  /** Stop watching the file; a no-op when already stopped. */
  def stop(): Unit = synchronized(timer.foreach(_.stop()))

  /**
   * One watch step: re-read the file when its modification time moved. Called
   * by the timer; public so a test can drive it without waiting for a tick.
   */
  def check(): Unit = synchronized:
    val moved =
      try Some(currentMtime()) != lastMtime
      catch case t if NonFatal(t) => lastMtime.isDefined
    if moved then load()

  private def currentMtime(): Long =
    Files.getLastModifiedTime(file).toMillis

  private def describe(t: Throwable): String =
    val msg = t.getMessage
    if msg == null || msg.isEmpty then t.getClass.getSimpleName else msg