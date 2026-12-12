package osui.common

/**
 * An alert / message box — `NSAlert` on macOS, a `MessageBox` on Windows, a
 * `GtkMessageDialog` on Linux.
 *
 * An alert is a short message (optionally with an informative sub-line) and a
 * row of buttons, shown *modally*: [[exec]] blocks until the user clicks one of
 * the buttons and returns that button's index (0-based, in the order the
 * buttons were added). The same index arrives on [[onButton]].
 *
 * The alert's [[UiComponent.text]] is its message, and writing it replaces the
 * message. Buttons are fixed at creation — a message box's buttons are part of
 * the question it asks, so they are not changed afterwards.
 */
trait UiAlert extends UiComponent:
  /** The alert's main message; also reported by [[UiComponent.text]]. */
  def message: String
  def message_=(s: String): Unit

  /** The alert's secondary, informative line (may be empty). */
  def informativeText: String
  def informativeText_=(s: String): Unit

  /** The button titles, in the order they were added. */
  def buttons: Seq[String]

  /**
   * Run the alert modally, blocking the calling thread until the user clicks a
   * button, then return that button's index (0-based). The same index arrives
   * on [[onButton]].
   */
  def exec(): Int

  /**
   * Register a listener fired when the user clicks a button, carrying the
   * clicked button's index. Returns a de-registration token.
   */
  def onButton(listener: AlertEvent => Unit): Subscription

  /** Remove a previously registered button listener. */
  def offButton(sub: Subscription): Unit
