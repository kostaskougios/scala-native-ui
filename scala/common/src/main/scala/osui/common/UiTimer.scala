package osui.common

/**
 * A periodic timer — a GCD dispatch-source timer on macOS (AppKit's `NSTimer`
 * only fires from a run loop; a GCD timer is driven by GCD's own threads and
 * fires without one), a `SetTimer` on Windows, a `g_timeout_add` on Linux.
 *
 * A timer is headless: it has no view, no geometry and no parent — it is a
 * periodic callback, not a widget. While it runs it fires [[onTick]] every
 * [[intervalMs]] milliseconds; the interval is fixed at creation.
 *
 * [[start]] makes the timer tick — the first tick lands a full interval after
 * it — and [[stop]] makes it fall silent again; both are no-ops when the timer
 * is already in that state. A running timer keeps ticking for the lifetime of
 * the process unless stopped, so callers stop the timers they start.
 *
 * The tick fires on the timer's own dispatch queue, not the UI thread: a
 * periodic callback is time-driven, and the queue that guarantees it is the
 * one that needs no run loop. A listener that touches UI must hop to the UI
 * thread itself.
 */
trait UiTimer extends UiDisposable:
  /** Stable identifier, echoed back on every tick event. */
  def id: Long

  /** The tick interval in milliseconds; fixed at creation. */
  def intervalMs: Int

  /** Whether the timer is currently ticking. */
  def isRunning: Boolean

  /** Start ticking; a no-op when already running. */
  def start(): Unit

  /** Stop ticking; a no-op when already stopped. */
  def stop(): Unit

  /**
   * Register a listener fired on every tick while the timer runs. Returns a
   * de-registration token.
   */
  def onTick(listener: TickEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offTick(sub: Subscription): Unit
