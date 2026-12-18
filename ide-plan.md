# Plan — AIDE, a plugin-based IDE in Scala 3

AIDE is a native UI IDE built on the osui Scala ↔ native UI bridge
(`common` + `macos` modules). The IDE **core** provides only the basics:
windows, the menu framework, the editor framework, project management and
the plugin host. Everything else — file management, settings, language
support — is a **plugin in its own sbt module**.

Legend: `[x]` implemented, `[ ]` not yet implemented.

Status: The module skeleton, IDE core, plugins, integration checks,
user-reported fixes, themes, tabbed editors and theme authoring are complete
and archived in `ide-plan-done.md`. One final visual review remains; see
Remaining work.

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

## Remaining work

- [x] Save and restore the complete window workspace on quit/relaunch:
  - [x] Persist every IDE window's bounds, divider position, panel placement, editor tabs and
    active tab, including unsaved document contents.
  - [x] Restore saved windows only after plugins have registered their panels;
    reopen saved project and files, skip stale files safely, and place newly
    contributed panels in a sensible default window.
  - [x] Add tests for multiple-window restoration, detached panels, tab order
    and selection, dirty document recovery, and malformed/stale session data.
- [ ] Implement flexible, detachable IDE windows. A window is a host for
  transferable UI surfaces rather than a fixed editor-plus-file-tree layout;
  each surface remains independently usable when moved.
  - [ ] Define a core dockable-surface contract and registry so editors, plugin
    panels and future built-in views (Problems, Terminal, etc.) can be hosted
    by any IDE window without window code depending on their implementation.
  - [ ] Give windows an appropriate presentation for their contents: a
    detached file tree opens by itself, while a window receiving a document
    tab can host that tab without creating a duplicate editor or panel.
  - [ ] Make drag payloads identify a surface and its owner; dropping on a
    window transfers that same surface, updates source/target layouts and
    preserves document and panel state.
    - [x] Route an editor-tab drop by stable editor id and transfer its live
      editor into the target window without reopening or losing dirty text.
    - [ ] Start tab-strip drag sessions and produce the editor-tab payload.
  - [ ] Support dragging a surface outside the IDE window to create a new
    window containing only the dragged surface; also allow subsequent drops
    into that window.
  - [ ] Define empty-window and close-window behavior: do not lose open
    documents or registered panels, and do not leave empty placeholder panes
    when a window hosts just one surface.
  - [ ] Add focused tests for panel-only detach, tab transfer, mixed-surface
    windows, tear-off window creation and window-close recovery; verify native
    drag-and-drop on macOS.
  - [x] Start implementation: a detached panel gets a panel-only window
    instead of taking the normal editor-window path.
- [ ] Perform a final visual pass across system, light and dark themes and the IDE surfaces; archive this item here when complete.
