package osui.ide

import osui.common.UiComponent
import osui.common.UiContainer
import osui.ui.ContextMenu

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
) extends DockableSurface:

  /** Where the first workspace places this panel when it has no saved layout. */
  var initialPlacement: PanelPlacement = PanelPlacement.Left
  override def surfaceId: String = id
  override def surfaceTitle: String = title
  override def surfaceKind: DockableSurfaceKind = DockableSurfaceKind.Panel
  /** The content widget, once the panel has been placed at least once. */
  private[ide] var content: Option[UiComponent] = None

  /** The window the panel is docked in, if any. */
  private[ide] var window: Option[IdeWindow] = None

  /** The split pane the panel is shown in, if any. */
  private[ide] var pane: Option[WorkspacePane] = None

  /** Whether the panel is currently closed rather than merely undocked. */
  private[ide] var closed: Boolean = false

  /** Plugin cleanup when this panel instance is closed. */
  private[ide] var onClose: Option[() => Unit] = None

  /**
    * A hook the plugin sets to decorate the panel's context menu: the
    * plugin's own items (e.g. New File) are added before the window manager's
    * "Move to …" lines. The hook is invoked every time the host rebuilds the
    * menu, so it must not retain the menu.
    */
  private[ide] var contextMenuHook: Option[ContextMenu => Unit] = None

  /**
    * Set the hook that decorates this panel's context menu. The hook is
    * called with the menu the window manager is building — the plugin adds
    * its own items to it, and the host adds the move lines afterwards.
    */
  def setContextMenuHook(hook: ContextMenu => Unit): Unit =
    contextMenuHook = Some(hook)

  /** Set cleanup to run when the user closes this panel. */
  def setCloseHook(hook: () => Unit): Unit =
    onClose = Some(hook)

  override def toString: String = s"IdePanel($id, $title)"
