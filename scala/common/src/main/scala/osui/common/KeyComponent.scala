package osui.common

/**
 * A component that reports key presses and releases.
 *
 * Keyboard focus decides which component receives key events: on macOS a
 * component must be the window's first responder (and the window key) before
 * real key events reach it. Press and release are separate listeners because a
 * shortcut is usually matched on the press.
 */
trait KeyComponent extends UiComponent:
  /** Register a listener fired when a key is pressed. Returns a de-registration token. */
  def onKeyDown(listener: KeyEvent => Unit): Subscription

  /** Remove a previously registered key-down listener. */
  def offKeyDown(sub: Subscription): Unit

  /** Register a listener fired when a key is released. Returns a de-registration token. */
  def onKeyUp(listener: KeyEvent => Unit): Subscription

  /** Remove a previously registered key-up listener. */
  def offKeyUp(sub: Subscription): Unit
