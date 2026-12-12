package osui.common

/**
 * A collapsible / disclosure section — an `NSView` carrying a disclosure
 * header on macOS, an expander on Windows, a `GtkExpander` on Linux.
 *
 * A section is a container whose children are shown when the section is
 * expanded and hidden when it is collapsed. Its header carries a disclosure
 * triangle and the section's [[UiComponent.text]]; clicking the header flips
 * the expanded state and fires [[onStateChanged]]. A section holds any number
 * of children and adopts them the same way the [[UiStack]] and [[UiBorder]]
 * do — a child created in one container can be moved into a section.
 *
 * The expanded state is the section's only state, and it is a plain on/off:
 * expanded (the children shown) maps to [[CheckState.On]] and collapsed (the
 * children hidden) to [[CheckState.Off]], so the section reports through the
 * same [[ToggleEvent]] the check box, switch and radio use. A freshly created
 * section is expanded.
 *
 * As with every stateful widget here, a programmatic write ([[setExpanded]])
 * is silent: only a user-driven header click reports an event.
 */
trait UiSection extends UiContainer:
  /**
   * Whether the section's children are shown. Writing it hides or shows them
   * without firing an event — only a user-driven header click reports one.
   */
  def isExpanded: Boolean
  def setExpanded(expanded: Boolean): Unit

  /**
   * Register a listener fired when the user expands or collapses the section,
   * carrying both the state that preceded the change and the new one (expanded
   * is [[CheckState.On]], collapsed [[CheckState.Off]]). Returns a
   * de-registration token.
   */
  def onStateChanged(listener: ToggleEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offStateChanged(sub: Subscription): Unit
