package osui.ide.settings

import osui.common.Subscription
import osui.common.UiTimer
import osui.ide.Settings
import osui.ui.Timer

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import scala.util.control.NonFatal

/**
 * The YAML-backed [[Settings]] store: the values of `settings.yaml`, read at
 * boot and kept in step with the file while the IDE runs.
 *
 * The file is the user's to edit — the store watches its modification time
 * with a [[UiTimer]] (a poll every `pollMs` milliseconds) and re-reads it when
 * it changes, notifying the change subscribers, so an edit needs no restart.
 * A file that is missing reads as the empty store; one that cannot be parsed
 * falls back to the empty store too and keeps the reason in [[loadError]] —
 * neither ever throws at the IDE. [[save]] writes the current values back in
 * the nested form [[Yaml.dump]] produces.
 *
 * Threading: [[get]] and [[keys]] answer from any thread; the reload fires on
 * the timer's own thread, so a listener that touches UI marshals itself (the
 * [[Settings]] contract says as much).
 *
 * @param file the `settings.yaml` to read and watch
 * @param pollMs how often the modification time is checked
 */
final class YamlSettings(val file: Path, val pollMs: Int = 1000) extends Settings:

  /** Guards the store's mutable state; listeners fire outside it. */
  private val lock = new Object

  private var values: Map[String, String] = Map.empty
  private var loadError: Option[String] = None
  private var lastMtime: Option[Long] = None

  private val listeners = new ConcurrentHashMap[Long, () => Unit]()
  private val subCounter = new AtomicLong(0L)

  private var timer: Option[UiTimer] = None

  // --- the Settings view ------------------------------------------------------

  override def get(key: String): Option[String] = synchronized(values.get(key))

  override def keys: Set[String] = synchronized(values.keySet)

  /** The reason the last read fell back to the empty store, when it did. */
  def error: Option[String] = synchronized(loadError)

  override def onChange(listener: () => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    sub

  override def offChange(sub: Subscription): Unit =
    if sub != null then listeners.remove(sub.handle)

  // --- reading and writing the file ----------------------------------------------

  /**
   * Read the file into the store. A missing file is the empty store with no
   * error (the defaults, by absence); a file that cannot be read or parsed is
   * the empty store with the reason in [[error]]. When the values changed, the
   * change subscribers fire — on this thread.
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
    val changed = synchronized:
      val changed = values != next || loadError != nextError
      values = next
      loadError = nextError
      lastMtime = mtime
      changed
    if changed then fireListeners()

  /**
   * Write `value` under `key` and persist the store to the file, then fire the
   * change listeners — the write path the Themes menu uses to record the
   * active theme. A write that cannot be persisted still updates the store for
   * this session (the reason lands in [[error]]); the listeners fire on this
   * thread, as with a reload.
   */
  def set(key: String, value: String): Unit = synchronized:
    if values.get(key) != Some(value) then
      values = values.updated(key, value)
      save()
      fireListeners()

  /**
   * Write the store's values back to the file in the nested form, and return
   * whether the write succeeded. A failed write leaves the store as it was.
   */
  def save(): Boolean = synchronized:
    try
      val text = Yaml.dump(values)
      Files.writeString(file, text, StandardCharsets.UTF_8)
      lastMtime = Some(currentMtime())
      true
    catch
      case t if NonFatal(t) =>
        loadError = Some(describe(t))
        false

  /** Whether the file's modification time differs from the last read's. */
  private def fileChanged: Boolean =
    val now =
      try Some(currentMtime())
      catch case t if NonFatal(t) => None
    now != lastMtime

  private def currentMtime(): Long =
    Files.getLastModifiedTime(file).toMillis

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
   * by the timer; public so a test (or a future on-demand refresh) can drive
   * it without waiting for a tick.
   */
  def check(): Unit = synchronized(if fileChanged then load())

  // --- listener dispatch ----------------------------------------------------------------

  private def fireListeners(): Unit =
    // Snapshot under the table's own iteration (weakly consistent, so a
    // listener that drops or adds itself mid-fire is safe); a subscriber's
    // failure is not the store's.
    val it = listeners.values().iterator()
    while it.hasNext do
      val listener = it.next()
      try listener()
      catch
        case t if NonFatal(t) => ()

  private def describe(t: Throwable): String =
    val msg = t.getMessage
    if msg == null || msg.isEmpty then t.getClass.getSimpleName else msg