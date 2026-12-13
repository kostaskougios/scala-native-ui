package osui.common

/**
 * A dialog window — a top-level window shown either modelessly ([[open]]) or
 * modally ([[exec]]), and dismissed with a result code.
 *
 * A dialog is the interactive counterpart of an [[UiAlert]]: where an alert is
 * a fixed message with buttons, a dialog is a window the application fills and
 * dismisses itself. It can be shown two ways:
 *   - [[open]] shows it *modelessly* — it appears and the caller keeps going;
 *   - [[exec]] shows it *modally* — it blocks the calling thread until the
 *     dialog is dismissed, then returns the result code.
 *
 * A dialog is dismissed by calling [[dismiss]] with the code the dismissal
 * reports; that code rides [[onDismiss]] and is what [[exec]] returns. The
 * dialog's [[UiComponent.text]] is its title, and writing it renames the
 * dialog. Like every other widget here, a programmatic dismissal is the only
 * thing that reports — there is no user gesture that bypasses [[dismiss]].
 *
 * A dialog is a [[UiContainer]]: it can hold the controls of the interaction
 * it frames — a settings dialog's fields, a commit dialog's message input —
 * parented in exactly as into a [[UiWindow]]. The controls live in the
 * dialog's content area; the dialog itself is dismissed (or disposed) as a
 * whole, children first.
 */
trait UiDialog extends UiContainer:
  /** The dialog's title; also reported by [[UiComponent.text]]. */
  def title: String
  def title_=(s: String): Unit

  /** Show the dialog modelessly and return immediately. */
  def open(): Unit

  /**
   * Run the dialog modally, blocking the calling thread until the dialog is
   * dismissed, then return the result code the dismissal reported. The same
   * code arrives on [[onDismiss]].
   */
  def exec(): Int

  /** Dismiss the dialog with `code`, firing [[onDismiss]]. */
  def dismiss(code: Int): Unit

  /**
   * Register a listener fired when the dialog is dismissed, carrying the result
   * code. Returns a de-registration token.
   */
  def onDismiss(listener: DialogEvent => Unit): Subscription

  /** Remove a previously registered dismiss listener. */
  def offDismiss(sub: Subscription): Unit
