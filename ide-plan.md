# Plan — AIDE, a plugin-based IDE in Scala 3

AIDE is a native UI IDE built on the osui Scala ↔ native UI bridge
(`common` + `macos` modules). The IDE **core** provides only the basics:
windows, the menu framework, the editor framework, project management and
the plugin host. Everything else — file management, settings, language
support — is a **plugin in its own sbt module**.

Legend: `[x]` implemented, `[ ]` not yet implemented.

Status: The module skeleton, IDE core, plugins, integration checks,
user-reported fixes, themes, tabbed editors, theme authoring, flexible
dockable windows and window management are complete and archived in
`ide-plan-done.md`. Flexible workspace views, recursive splits, session
persistence, multi-instance movable views, filesystem refresh and shared
documents are complete below.

## Architecture at a glance

```
scala/aide          AIDE launcher (main class, wires core + all plugins)
scala/ide           IDE core: plugin host, windows, menus, editor framework,
                    project management, settings SPI (in-memory default)
scala/ide-settings  plugin: YAML settings engine (~/.aide/settings.yaml,
                    keys.yaml), auto-reload
scala/ide-files     plugin: tree file view of the open project
scala/ide-csv       plugin: CSV syntax highlighting (.csv)
scala/ide-xml       plugin: XML highlighting + autocomplete (.xml),
                    "Format" submenu in the Edit menu
scala/ide-git       plugin: git operations via the `git` command, own menu
                    when the project dir is a configured git repo
```

- Plugins are discovered with `java.util.ServiceLoader`
  (`META-INF/services/osui.ide.IdePlugin`), so each plugin module is just a
  classpath entry; the core never depends on a plugin.
- Panels (file manager, errors panel, …) live in `Stack` containers.
  `Stack.add` reparents natively (`removeFromSuperview` + adopt), so moving a
  panel between windows is remove-from-old-stack + add-to-new-stack; a new
  native `reparent` covers moving into any other container.
- Settings follow a SPI: the core defines the contract with an in-memory
  default; the `ide-settings` plugin supplies the YAML implementation
  (auto-reloaded) and registers it with the host.

## Flexible workspace and registered views

### Flexible split workspace and registered views

- [x] Add a plugin-facing view-provider registry and View-menu actions for
  creating registered views. Start with File Tree and Editor.
- [x] Replace the fixed window layout with a recursive split tree. Support
  horizontal/vertical splitting of the active pane, removing a split, and
  dropping a view onto the exact pane under the pointer. Route a file opened
  from the tree to the nearest editor view in the target pane.
- [x] Persist and restore each window's split topology, orientations, divider
  positions, view instances and editor state; retain compatibility with saved
  layouts from before recursive splits.

## Multi-instance movable views and shared documents

The workspace should treat each visible component as an independent instance:
opening a File Tree in another window creates another tree rather than moving
the only one, and an Editor view can be moved as a complete tab group instead
of only moving one editor tab. Every instance remains draggable between panes
and windows, or can be torn off into its own window. File trees follow recursive
filesystem changes, and editors holding the same normalized path share live
text and dirty state.

- [x] Make View-menu providers create independent instances, with unique
  surface identities, rather than implicitly revealing/moving a singleton.
- [x] Allow the complete Editor view (its full tab group) to be dragged to a
  pane/window and torn off; retain per-tab dragging as a separate operation.
- [x] Allow multiple file-tree instances to coexist across windows and keep
  each instance's selection and expansion state independent.
- [x] Watch the entire project tree for nested additions/removals and refresh
  every open tree instance, not only when the project root's timestamp changes.
- [x] Synchronize text and dirty state between open editor tabs for the same
  normalized file path, without recursive change notifications.
- [x] Restore and reconcile multiple view instances and shared documents with
  saved workspace layouts, including stable instance identity.
- [x] Add focused tests for multi-window repeated views, whole-editor-group
  drag/drop, nested filesystem changes, and same-file editing synchronization.
