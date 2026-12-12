package osui.common

/**
 * A search field — `NSSearchField` on macOS, a search `EDIT` control on
 * Windows, a `GtkSearchEntry` on Linux.
 *
 * The search sibling of [[UiTextField]]: the same single-line text surface and
 * the same text-change event, plus the distinctive search behaviour — the user
 * submits what they typed, which fires [[onSearch]]. A search field carries a
 * placeholder hint while it is empty.
 *
 * As with every stateful widget here, a programmatic write ([[UiComponent.text_=`]])
 * is silent: only a user-driven edit or submission reports an event.
 */
trait UiSearchField extends UiTextField:
  /**
   * Register a listener fired when the user submits a search (presses Return),
   * carrying the activation. Returns a de-registration token.
   */
  def onSearch(listener: ActionEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSearch(sub: Subscription): Unit
