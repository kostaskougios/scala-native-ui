package osui.common

/**
 * The application menu bar — the bar of named menus across the top of the
 * screen.
 *
 * On macOS the menu bar is application-global: there is exactly one
 * (`NSApp.mainMenu`) and every window shares it, so the per-window menu of
 * other toolkits is this one bar. (Windows and Linux attach a menu bar to each
 * window; on macOS the same structure serves every window.)
 *
 * Like a [[UiTimer]] a menu bar is headless: it has no geometry and no parent
 * of its own — it belongs to the application, not to a window. Its structure
 * is its top-level menus, in the order they were added: [[addMenu]] appends a
 * named menu and returns it, [[removeMenu]] takes one back out, and [[menus]]
 * reports them all.
 */
trait UiMenuBar extends UiDisposable:
  /** Stable identifier for this menu bar. */
  def id: Long

  /** The bar's top-level menus, in the order they were added. */
  def menus: Seq[UiMenu]

  /** Append a top-level menu named `title` to the bar and return it. */
  def addMenu(title: String): UiMenu

  /**
   * Remove a top-level menu from the bar. A menu the bar does not hold — one
   * that was already removed, or that belongs to another bar — is left alone.
   */
  def removeMenu(menu: UiMenu): Unit
