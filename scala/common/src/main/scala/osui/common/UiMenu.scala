package osui.common

/**
 * A top-level menu in the menu bar — the named menu that hangs from the bar.
 *
 * A menu is created by [[UiMenuBar.addMenu]] and taken back out by
 * [[UiMenuBar.removeMenu]]; it exists as part of the bar it was added to. Its
 * title is the label the bar shows for it, and writing the title renames it.
 *
 * What the menu drops down is its [[items]]: plain [[UiMenuItem]] lines,
 * [[UiMenu.addSeparator separator]] lines, tickable [[UiCheckMenuItem check
 * items]] and the mutually exclusive [[UiRadioMenuItem radio items]] of a
 * [[UiMenuRadioGroup]]. They are added in order and reported back in that
 * order, so the dropdown mirrors the order they were added.
 */
trait UiMenu extends UiDisposable:
  /** Stable identifier for this menu. */
  def id: Long

  /** The menu's title — the label the menu bar shows for it. */
  def title: String
  def title_=(s: String): Unit

  /** The menu's items, in the order they were added. */
  def items: Seq[UiMenuItem]

  /** Append a plain menu item named `title` and return it. */
  def addItem(title: String): UiMenuItem

  /** Append a separator line to the menu and return it. */
  def addSeparator(): UiMenuItem

  /**
   * Append a submenu named `title` to the menu and return it. The submenu is
   * itself a [[UiMenu]]: its own items (including further submenus) are added
   * through the very same API, so a menu tree of any depth can be built.
   *
   * A submenu belongs to the menu that created it and lives for the lifetime
   * of the menu bar — like the bar itself, it is not separately disposed.
   */
  def addSubmenu(title: String): UiMenu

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
