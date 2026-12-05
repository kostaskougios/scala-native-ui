package osui.macos

/**
 * Entry point to the macOS UI subsystem. Owns the singleton JNI bridge and the
 * AppKit run-loop lifecycle.
 *
 * Threading model
 * ---------------
 * AppKit requires UI objects to be created and used from the main thread.
 * The JVM's `main` thread is NOT AppKit's main thread
 * (`pthread_main_np()` returns 0), but GCD's main dispatch queue can still
 * service blocks from it. The native module marshals every AppKit call onto
 * the main dispatch queue.
 *
 * For interactive use, [[runApp]] runs the AppKit event loop on the main
 * thread while the body executes, so windows stay open and events are
 * delivered. For unit tests, [[withApp]] boots the app and runs a body that
 * returns, then stops the loop.
 */
object MacOs {
  /** Lazily-created, thread-safe JNI facade. */
  lazy val nativeBridge: JniBridge = {
    NativeLoader.ensureLoaded()
    new JniBridge
  }

  /** Create the shared NSApplication. Must be called before any UI work. */
  def start(): Long = nativeBridge.nAppStart()

  /** Block the current thread running the AppKit event loop. */
  def runLoop(): Unit = nativeBridge.nRunLoop()

  /** Stop the AppKit event loop (causes [[runLoop]] to return). */
  def stop(): Unit = nativeBridge.nAppStop()

  /**
   * Fire a click on the given button on the AppKit main thread. Intended for
   * tests and examples that demonstrate the action-event path without a
   * physical mouse click. Safe to call from any thread.
   */
  def simulateClick(button: MacButton): Unit =
    nativeBridge.nSimulateClick(button.nativeHandle)

  /**
   * Run `body` inside a properly-bootstrapped AppKit session for interactive
   * use (examples). The AppKit event loop runs on the current thread so the
   * window stays visible; `body` is responsible for stopping the loop (e.g.
   * by closing the last window) or may simply block.
   *
   * Typical usage:
   * {{{
   * MacOs.runApp {
   *   val win = MacWindow.create("Demo", 320, 200)
   *   val btn = MacButton.create("Click", win)
   *   btn.onAction(e => println("clicked"))
   *   win.open()
   * }
   * }}}
   */
  def runApp(body: => Unit): Unit = {
    start()
    try body
    finally stop()
  }
}