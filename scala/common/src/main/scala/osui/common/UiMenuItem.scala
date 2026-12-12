package osui.common

/**
 * A single item in a menu's dropdown — a plain line of text that, when the user
 * activates it, fires an [[ActionEvent]].
 *
 * Like the menu and menu bar it belongs to, a menu item is headless: it has no
 * geometry and no parent of its own — it is a line in a dropdown, not a widget
 * in a window. Its title is the label the dropdown shows for it, and writing the
 * title renames it.
 */
trait UiMenuItem extends UiDisposable:
  /** Stable identifier for this menu item. */
  def id: Long

  /** The item's title — the label the dropdown shows for it. */
  def title: String
  def title_=(s: String): Unit

  /**
   * Register a listener fired when the user activates the item. Returns a
   * de-registration token.
   */
  def onAction(listener: ActionEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offAction(sub: Subscription): Unit

  /**
   * Turn the item into a standard editing action instead of a plain action
   * item: activating it runs the toolkit's own editing command on the focused
   * widget rather than firing an [[ActionEvent]]. The recognized names are
   * `"undo"`, `"redo"`, `"cut"`, `"copy"`, `"paste"` and `"selectAll"`; an
   * unrecognized name leaves the item unchanged.
   *
   * The command is routed through the responder chain to the window's first
   * responder, which is also what decides whether the item is enabled — the
   * item lights up exactly when the focused widget can carry out the command.
   */
  def setStandardAction(action: String): Unit

  /**
   * Set the keyboard shortcut the item shows and answers to: the characters
   * typed with the modifiers held (a [[KeyModifiers]] bitmask). An empty
   * `chars` removes the shortcut. Writing a shortcut does not fire any event.
   */
  def setKeyEquivalent(chars: String, modifiers: Int): Unit
