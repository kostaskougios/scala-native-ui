package osui.macos

/**
 * Entry point to the macOS UI subsystem. Owns the singleton JNI bridge and the
 * AppKit run-loop lifecycle.
 *
 * Threading model
 * ---------------
 * AppKit requires UI objects to be created and used from the main thread.
 * The JVM's `main` thread is NOT AppKit's main thread, so the native module
 * marshals every AppKit call onto GCD's main dispatch queue.
 *
 * Two flavours of bootstrap are provided:
 *   - [[runApp]]          — builds the UI and returns (used by tests)
 *   - [[runAppInteractive]] — builds the UI and then pumps the AppKit event
 *     loop until [[requestStop]] is called (used by the examples)
 */
object MacOs {
  /** Lazily-created JNI facade. */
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
   * tests and examples that exercise the action-event path without a physical
   * mouse click.
   */
  def simulateClick(button: MacButton): Unit =
    nativeBridge.nSimulateClick(button.nativeHandle)

  /**
   * Run `body` inside a bootstrapped AppKit session. `body` builds the UI and
   * returns immediately; suitable for tests where no event pumping is needed.
   */
  def runApp(body: => Unit): Unit = {
    start()
    try body
    finally stop()
  }

  /**
   * Interactive bootstrap: starts AppKit, builds the UI in `body`, then pumps
   * the AppKit event loop on the current thread until [[requestStop]] is
   * called — typically from an event listener such as a window-close handler.
   *
   * {{{
   * MacOs.runAppInteractive {
   *   val win = MacWindow.create("Demo", 320, 200)
   *   val btn = MacButton.create("Click", win)
   *   btn.onAction(_ => println("clicked"))
   *   win.onClose(() => MacOs.requestStop())
   *   win.open()
   * }
   * }}}
   */
  def runAppInteractive(body: => Unit): Unit = {
    start()
    try {
      body
      runLoop()
    } finally stop()
  }

  /** Ask [[runLoop]] to return; safe to call from any event listener. */
  def requestStop(): Unit = stop()
}