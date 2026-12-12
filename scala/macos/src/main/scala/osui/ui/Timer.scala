package osui.ui

import osui.common.Subscription
import osui.common.TickEvent
import osui.common.UiTimer
import osui.common.WidgetIds
import osui.macos.JniBridge
import osui.macos.TickCallback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * A periodic timer — a GCD dispatch-source timer on macOS, a `SetTimer` on
 * Windows, a `g_timeout_add` on Linux.
 *
 * A timer is headless: it has no view, no geometry and no parent — it is a
 * periodic callback, not a widget. While it runs it fires [[onTick]] every
 * [[intervalMs]] milliseconds; the interval is fixed at creation, so it is
 * carried on the instance (like the rating control's `maxRating`) and mirrored
 * natively, where a non-positive interval clamps to 1 ms.
 *
 * The native layer routes the tick through the timer's own GCD queue and
 * echoes the same native handle; this class fans that single native callback
 * out to every registered listener. The tick fires on the timer's own dispatch
 * queue, not the UI thread — a listener that touches UI must hop itself.
 *
 * A running timer keeps ticking for the lifetime of the process unless
 * stopped, so callers stop the timers they start.
 */
final class Timer private (
    private[osui] var nativeHandle: Long,
    private[osui] val bridge: JniBridge,
    val componentId: Long,
    val intervalMs: Int
) extends UiTimer with DisposableSupport:

  /** Listeners registered against this timer, keyed by subscription handle. */
  private val listeners = new ConcurrentHashMap[Long, TickEvent => Unit]()
  private val installMarker = new AtomicBoolean(false)
  private val subCounter = new AtomicLong(0L)

  override def id: Long = componentId

  override def isRunning: Boolean = bridge.nTimerIsRunning(nativeHandle)

  override def start(): Unit = bridge.nTimerStart(nativeHandle)

  override def stop(): Unit = bridge.nTimerStop(nativeHandle)

  /** Register a tick listener; installs the native callback once. */
  override def onTick(listener: TickEvent => Unit): Subscription =
    val sub = Subscription(subCounter.incrementAndGet())
    listeners.put(sub.handle, listener)
    ensureNativeListenerInstalled()
    sub

  /**
   * Remove a listener and detach from native when none remain. Detaching does
   * not stop the timer: a running timer keeps ticking, it just notifies nobody
   * (the native layer drops the tick on the floor when no callback is
   * registered). A fresh registration reinstalls the native callback.
   */
  override def offTick(sub: Subscription): Unit =
    if sub != null then
      listeners.remove(sub.handle)
      if listeners.isEmpty then
        bridge.nTimerSetTickCallback(nativeHandle, null)
        installMarker.set(false)

  /** How many listeners are currently attached. Primarily for tests. */
  def listenerCount: Int = listeners.size

  private def ensureNativeListenerInstalled(): Unit =
    if installMarker.get() then return
    installMarker.set(true)
    val callback = new TickCallback:
      // The native layer reports the tick on the timer's own queue; the routing
      // key is this timer, so events cannot cross between timers.
      override def onTick(): Unit =
        val evt = TickEvent(componentId)
        listeners.forEach((_, l) => l(evt))
    bridge.nTimerSetTickCallback(nativeHandle, callback)

object Timer:
  /**
   * Create a timer that ticks every `intervalMs` milliseconds. The timer
   * starts stopped; [[Timer.start]] makes it tick. A non-positive interval
   * clamps to 1 ms, natively and here, so the carried interval matches what
   * the native layer ticks at.
   */
  def create(intervalMs: Int): Timer =
    val bridge = Ui.nativeBridge
    val handle = bridge.nTimerCreate(intervalMs)
    new Timer(handle, bridge, WidgetIds.next(), math.max(1, intervalMs))