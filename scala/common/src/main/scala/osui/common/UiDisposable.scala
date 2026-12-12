package osui.common

/**
 * A component that can release the native resources it holds.
 *
 * `dispose()` releases the component's native handle and every resource tied
 * to it: callback registrations are removed (no more events fire), a timer is
 * cancelled, a window is untracked and released, and a view is removed from
 * its parent and released. After disposal the component is inert: every method
 * is a no-op and [[isDisposed]] is `true`. Disposing an already-disposed
 * component is a no-op.
 */
trait UiDisposable:
  /** Release the native resources held by this component. */
  def dispose(): Unit

  /** Whether this component has been disposed. */
  def isDisposed: Boolean
