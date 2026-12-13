package osui.ide

import osui.common.UiComponent
import osui.common.UiContainer

/**
 * A dockable panel — a named content widget the window manager places in a
 * window's panel stack and moves between windows. The core docks the output /
 * errors panel; plugins dock their own (the file tree, for instance).
 *
 * A panel has an id, a title and a content widget. The content is built by
 * `factory` when the panel is first placed in a window — a panel outlives the
 * window it was created in, so the factory builds a fresh content widget
 * whenever the panel is (re)placed after its previous window went away. While
 * the panel is placed, its content is a card of the window's stack; moving the
 * panel is a remove-from-old-stack + add-to-new-stack, which reparents the
 * content natively.
 *
 * @param id stable identifier, unique across the registered panels
 * @param title the panel's title — what its window's reports call it
 * @param factory builds the content widget inside the stack it is placed in
 */
final class IdePanel(
    val id: String,
    val title: String,
    val factory: UiContainer => UiComponent
):
  /** The content widget, once the panel has been placed at least once. */
  private[ide] var content: Option[UiComponent] = None

  /** The window the panel is docked in, if any. */
  private[ide] var window: Option[IdeWindow] = None

  override def toString: String = s"IdePanel($id, $title)"