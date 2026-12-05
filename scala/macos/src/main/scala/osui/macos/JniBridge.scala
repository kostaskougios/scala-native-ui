package osui.macos

/**
 * Low-level JNI facade. Every method here is a thin `@native` binding to a
 * C function in the macOS native module. This is the ONLY place that contains
 * `native` declarations — traits cannot declare them in Scala 3, so all JNI
 * entry points live in concrete classes.
 *
 * The `handle` values are 64-bit native pointers returned by the OS as opaque
 * longs; Scala never dereferences them.
 */
class JniBridge {
  NativeLoader.ensureLoaded()

  // ---- application lifecycle ----
  /** Create the shared NSApplication. Must be called before any UI work. */
  @native def nAppStart(): Long
  /** Block the current (main) thread running the AppKit event loop. */
  @native def nRunLoop(): Unit
  /** Stop the AppKit event loop (causes nRunLoop to return). */
  @native def nAppStop(): Unit

  // ---- window ----
  @native def nWindowCreate(title: String, x: Int, y: Int, w: Int, h: Int): Long
  @native def nWindowOpen(handle: Long): Unit
  @native def nWindowClose(handle: Long): Unit
  @native def nWindowSetTitle(handle: Long, title: String): Unit
  @native def nWindowTitle(handle: Long): String
  @native def nWindowShow(handle: Long): Unit

  // ---- button ----
  @native def nButtonCreate(parent: Long, title: String, x: Int, y: Int, w: Int, h: Int): Long
  @native def nButtonSetTitle(handle: Long, title: String): Unit
  @native def nButtonGetTitle(handle: Long): String
  @native def nButtonSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nButtonIsEnabled(handle: Long): Boolean
  @native def nButtonSetVisible(handle: Long, visible: Boolean): Unit
  @native def nButtonSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit

  // ---- event wiring ----
  /** Associate a Scala callback object with a native handle so events route back. */
  @native def nSetActionCallback(handle: Long, callback: ActionCallback): Unit

  /** Fire a click on the main queue as if the user clicked (for tests). */
  @native def nSimulateClick(handle: Long): Unit
}

/** The Scala-side callback contract the native code invokes on the main thread. */
trait ActionCallback {
  def onClick(componentId: Long): Unit
}