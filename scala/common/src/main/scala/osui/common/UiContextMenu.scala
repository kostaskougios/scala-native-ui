package osui.common

/**
 * A pop-up / context menu — a menu that appears where the user asks for it
 * (typically a right-click / control-click on a widget) rather than hanging
 * from the menu bar.
 *
 * A context menu is created by the toolkit's factory and attached to a widget
 * with [[UiComponent.contextMenu_=]]; right-clicking that widget pops it up.
 * It can also be shown on demand, at a point, with [[popUp]].
 *
 * What the menu pops up with is its [[items]]: plain [[UiMenuItem]] lines,
 * [[UiMenu.addSeparator separator]] lines, tickable [[UiCheckMenuItem check
 * items]] and the mutually exclusive [[UiRadioMenuItem radio items]] of a
 * [[UiMenuRadioGroup]] — the same items a menu-bar [[UiMenu]] carries. They are
 * added in order and reported back in that order, so the pop-up mirrors the
 * order they were added.
 */
trait UiContextMenu extends UiDisposable:
  /** Stable identifier for this context menu. */
  def id: Long

  /** The menu's items, in the order they were added. */
  def items: Seq[UiMenuItem]

  /** Append a plain menu item named `title` and return it. */
  def addItem(title: String): UiMenuItem

  /** Append a separator line to the menu and return it. */
  def addSeparator(): UiMenuItem

  /**
   * Append a tickable check item named `title` and return it. `checked` is its
   * initial state.
   */
  def addCheckItem(title: String, checked: Boolean): UiCheckMenuItem

  /**
   * Create an empty radio group whose members this menu will host. The group
   * owns the exclusivity: selecting one of its [[UiRadioMenuItem radio items]]
   * clears the others.
   */
  def addRadioGroup(): UiMenuRadioGroup

  /**
   * Append a radio item named `title` to the menu and make it a member of
   * `group`. `selected` is its initial selection; the group keeps at most one
   * member selected.
   */
  def addRadioItem(title: String, group: UiMenuRadioGroup, selected: Boolean): UiRadioMenuItem

  /**
   * Remove an item from the menu. An item the menu does not hold — one that was
   * already removed, or that belongs to another menu — is left alone.
   */
  def removeItem(item: UiMenuItem): Unit

  /**
   * Pop the menu up at the point (`x`, `y`) and block until it is dismissed.
   * The point is relative to the widget the menu is attached to
   * ([[UiComponent.contextMenu]]); a menu that is not attached pops up at
   * (`x`, `y`) in screen coordinates.
   */
  def popUp(x: Int, y: Int): Unit

  /**
   * The OS-native handle of this context menu, used to attach it to a widget
   * and to pop it up. Like every [[UiComponent]] handle it is an implementation
   * detail of the OS module, deliberately not part of the public API.
   */
  private[osui] def nativeHandle: Long
