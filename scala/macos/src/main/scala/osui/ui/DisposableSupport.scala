package osui.ui

import osui.macos.JniBridge

import java.util.concurrent.atomic.AtomicBoolean

/**
 * The shared disposal implementation behind [[osui.common.UiDisposable]].
 *
 * Every native component holds one resource: its native handle — an
 * Objective-C object pointer — created on demand and, until now, never
 * released. [[dispose]] releases it: the callback registrations are removed
 * natively (so no event can fire again), the native object is released on the
 * main queue, and the handle is zeroed here, so every later call is a no-op —
 * the native entry points all guard on a zero handle. Disposing twice is a
 * no-op the second time.
 *
 * The handle is carried as a `var` precisely so disposal can zero it: a
 * disposed component stays inert without every method having to check.
 * Disposal belongs to the thread that owns the component (the UI thread in
 * practice); disposing concurrently with use is not supported.
 *
 * Components that own other components — a window over its children, a menu
 * bar over its menus, a radio group over its members — dispose theirs first
 * (see the `dispose` overrides in those classes) and then call
 * `super.dispose()`, so every member is released before the parent's own
 * native object goes.
 */
private[osui] trait DisposableSupport:

  /** The component's native handle; zeroed by [[dispose]]. */
  private[osui] var nativeHandle: Long

  /** The bridge this component calls through. */
  private[osui] def bridge: JniBridge

  private val disposed = new AtomicBoolean(false)

  /** Release the native resources held by this component. */
  def dispose(): Unit =
    if disposed.compareAndSet(false, true) then
      val h = nativeHandle
      nativeHandle = 0L
      if h != 0L then bridge.nDispose(h)

  /** Whether this component has been disposed. */
  def isDisposed: Boolean = disposed.get()