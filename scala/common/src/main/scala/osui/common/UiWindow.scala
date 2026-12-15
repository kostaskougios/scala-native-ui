package osui.common

/** A top-level window. */
trait UiWindow extends UiContainer:
  def title: String
  def title_=(s: String): Unit

  /** Show the window, centred and made key/frontmost if possible. */
  def open(): Unit

  /** Bring the window forward without necessarily making it key. */
  def show(): Unit

  /** Hide the window without destroying it, so [[show]] can bring it back. */
  def hide(): Unit

  /** Whether the window is currently on screen. */
  def isVisible: Boolean

  /** Close and release the window. */
  def close(): Unit

  /**
   * The window's frame in screen coordinates. The origin convention belongs to
   * the toolkit (AppKit's origin is the bottom-left), so treat this as an
   * opaque round-trip of [[setBounds]] rather than portable screen maths.
   */
  def bounds: Rectangle

  /** Move and resize the window. */
  def setBounds(r: Rectangle): Unit

  /**
   * The screen the window is on, if any. A window the toolkit cannot place on
   * a display — or one that has been disposed — reports None.
   */
  def screen: Option[UiScreen]

  /** Minimise the window (into the Dock on macOS, the taskbar elsewhere). */
  def minimize(): Unit

  /** Restore a minimised window. */
  def deminimize(): Unit

  /** Whether the window is currently minimised. */
  def isMinimized: Boolean

  /** Toggle maximised state, as the window's zoom button would. */
  def maximize(): Unit

  /** Whether the window is currently maximised. */
  def isMaximized: Boolean

  /** Bring the window above every other window. */
  def raise(): Unit

  /** Send the window below every other window. */
  def lower(): Unit

  /** Activate the application and make this window the key (focused) window. */
  def activate(): Unit

  /** Whether this window is the application's key window. */
  def isActive: Boolean

  /** Whether the window may take keyboard focus at all. */
  def isFocusable: Boolean
  def setFocusable(focusable: Boolean): Unit

  /**
   * The window's current appearance: the one forced on it, or — when it
   * follows the system ([[Appearance.System]]) — the OS appearance it
   * resolves to.
   */
  def appearance: Appearance

  /**
   * Force the window's appearance: [[Appearance.System]] makes it follow the
   * OS again; [[Appearance.Light]] / [[Appearance.Dark]] override the OS
   * setting for this window.
   */
  def appearance_=(a: Appearance): Unit

  /**
   * Register a listener fired when the user closes the window (by clicking the
   * close button, pressing the platform's close shortcut, or calling
   * [[close]]). Examples use this to know when to stop the event loop.
   */
  def onClose(listener: () => Unit): Subscription

  /** Remove a previously registered close listener. */
  def offClose(sub: Subscription): Unit
