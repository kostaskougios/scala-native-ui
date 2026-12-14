# Plan — AIDE, a plugin-based IDE in Scala 3

AIDE is a native UI IDE built on the osui Scala ↔ native UI bridge
(`common` + `macos` modules). The IDE **core** provides only the basics:
windows, the menu framework, the editor framework, project management and
the plugin host. Everything else — file management, settings, language
support — is a **plugin in its own sbt module**.

Legend: `[x]` implemented, `[ ]` not yet implemented.

Status: the module skeleton (§1), the IDE core (§2), the plugins (§3) and the
integration checks (§4) are complete, and every user-reported fix (§5) is
shipped. The open, forward-looking work is **§6 — themes**: making the IDE
follow the OS appearance and switch between named themes stored under
`~/.aide/themes/`.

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

## 0. UI-lib gaps to close first (tracked in ui-lib-plan.md too)

The IDE needs UI primitives the bridge does not expose yet. Each item below
gets added to `ui-lib-plan.md`, implemented in `common` + `macos` (Scala +
ObjC + JNI), and tested before the IDE builds on it.

- [x] Menu — submenu: `UiMenu.addSubmenu(title): UiMenu` (native NSMenuItem
  carrying an NSMenu; existing item APIs already resolve `[parent submenu]`)
- [x] Menu item — standard action (cut / copy / paste / select all / undo /
  redo via responder-chain selectors) + key equivalent
- [x] Text area — syntax highlighting: apply foreground/background/font
  attributes to a character range
- [x] Text area — caret position, selection range, insert-at-caret, caret
  rect in screen coordinates (for popup positioning)
- [x] Text area — key events (key down/up delivered to the text area itself,
  not only the separate Keyboard widget)
- [x] Native reparent: move a widget to another container/window after
  creation (`removeFromSuperview` + re-attach), with a Scala `moveTo` helper
- [x] Rebuild `libosui_jni.dylib` and re-run the UI-lib test suites

## 1. Build & module skeleton

- [x] Add `ide`, `ide-settings`, `ide-files`, `ide-csv`, `ide-xml`, `ide-git`
  and `aide` modules to `build.sbt` (root aggregates them; plugins depend on
  `common` + `macos`; `ide` core depends on `common` + `macos`; `aide`
  depends on everything, `fork := true` + `-XstartOnFirstThread`)
- [x] Every module compiles with an empty skeleton

## 2. AIDE core (`scala/ide`)

- [x] Plugin SPI: `IdePlugin` (id, name, onLoad/onUnload, menu contribution,
  editor contribution, project hooks), `IdeHost` facade
- [x] Plugin discovery: `ServiceLoader` scan of `META-INF/services`,
  ordered load, unload on shutdown, load errors reported but non-fatal
- [x] Settings SPI in core: read-only settings view + change subscription,
  in-memory default store (the `ide-settings` plugin replaces it)
- [x] Key bindings: command registry (id → runnable), binding resolution from
  a keys table, dispatch on editor key events
- [x] Window manager: create/close multiple windows, track open windows,
  route close events; each window hosts panels in a stack
- [x] Panels: a dockable panel registry — an errors/output panel provided by
  the core (plugins report messages to it) and panels contributed by plugins
  (e.g. the file tree); each panel has an id, title and content widget
- [x] Panel moving: move a panel (file manager / errors panel) between
  windows via the stacks; windows without a panel show a placeholder
- [x] Menu framework: build the menu bar —
  - [x] File menu: New, Open File…, Open Project…, Close File, Save, Save
    As…, Close Window, Quit
  - [x] Edit menu: Undo, Redo, Cut, Copy, Paste, Select All
  - [x] Plugin menu contribution API: plugins add whole menus or submenus to
    existing IDE menus (e.g. XML's "Format" submenu under Edit)
- [x] Project management: Open Project via folder chooser; the project is a
  user-chosen directory; remember it; notify plugins of open/close
- [x] Editor framework (a powerful text editor):
  - [x] Editor widget built on `UiTextArea` (text get/set, dirty flag)
  - [x] File type registry: plugins register file extensions → editor
    configuration (highlighting rules, autocomplete provider)
  - [x] Syntax highlighting engine: rules applied to the text area via the
    new range-attribute API, re-applied on text change
  - [x] Autocomplete: trigger on typing/key binding, candidate popup near the
    caret, filter-as-you-type, insert on accept, dismiss on escape
  - [x] Pluggable editor actions: plugins register actions (id, key binding,
    context-menu entry) that operate on the active editor
  - [x] Open/save files into editors; extension → editor configuration lookup
- [x] AIDE launcher (`scala/aide`): `main` boots the host, loads plugins,
  opens the first window; quits cleanly

## 3. Plugins

### 3.1 Settings plugin (`scala/ide-settings`)

- [x] Minimal YAML reader/writer (hand-written, no external deps; nested maps,
  scalars, comments) — enough for settings + key bindings
- [x] `~/.aide/settings.yaml` store: load, save, register with the core host
- [x] Auto-reload: poll the file's mtime with `UiTimer`; on change, re-read
  and notify subscribers (user-editable file must not need a restart)
- [x] `keys.yaml`: load configurable key bindings into the core's command
  registry; auto-reload like settings.yaml
- [x] Missing/corrupt files: fall back to defaults, never crash

### 3.2 File tree plugin (`scala/ide-files`)

- [x] Tree view (`UiTree`) of the open project's directory hierarchy
- [x] Double-click / action opens a file in the editor (text files)
- [x] Refresh on project change; sensible sort (dirs first)
- [x] Lives in a panel that the window manager can move between windows

### 3.3 CSV editor plugin (`scala/ide-csv`)

- [x] Register the `.csv` extension with the editor framework
- [x] Syntax highlighting: header row vs data rows, delimiter/column tinting
- [x] Highlighting survives edits (re-applied on text change)

### 3.4 XML editor plugin (`scala/ide-xml`)

- [x] Register the `.xml` extension with the editor framework
- [x] Syntax highlighting: tags, attribute names, attribute values, comments,
  text content
- [x] Autocomplete: detect elements & attributes **from the file being
  edited** (parse the document, offer open elements / in-scope attributes)
- [x] Add a "Format" submenu to the Edit menu (re-indent / pretty-print the
  active XML editor)

### 3.5 Git plugin (`scala/ide-git`)

- [x] Detect whether the project directory is a configured git repo
- [x] Add its own menu to the menu bar **only when** the project is a git
  repo (removed when the project changes / closes)
- [x] Operations shell out to the `git` command: status, add, commit, log,
  push, pull; results surfaced to the user (output panel / alerts)
- [x] Errors (not a repo, git missing, command failure) reported, never fatal

## 4. Integration & polish

- [x] `sbt aide/run` starts AIDE with all plugins loaded
- [x] End-to-end smoke: open a project, browse the file tree, open a .csv and
  a .xml file (highlighting + XML autocomplete), edit the XML "Format"
  submenu, git menu appears for a repo, settings/keys reload on edit
- [x] Multi-window check: open a second window, move the file-manager panel
  and the errors panel into it, move them back
- [x] Tick every box above; update `ui-lib-plan.md` for the closed UI gaps
- [x] Commit per convention (`qwen4:35b-a3b-nvfp4: …`) after each phase

## 5. Fixes

- [x] AIDE should open the last open project (use a file in ~/.aide/ to remember that) or if a command line directory is passed, it should open that
- [x] AIDE should have a representative icon
- [x] The first menu says "java", rename to "File"
- [x] Right clicking on the file panel should allow the user to create a new file or directory
- [x] The file panel should have icons for files. Files should have a generic icon, directories a folder icon. Plugins can register icons for the file
  types they register, i.e. the xml plugin should register an appropriate icon. Also the file panel should be monitoring the root folder for changes.
  Finally when double clicking a file, it should open it at the editor (currently it seems it does something like rename but when changing the name, it reverts back)
- [x] Panels should be detachable to windows and draggable to other windows. Also panels should be resizable.
- [x] The left panel shows the boot log instead of the file manager: the stack
  adopts a widget's inner view and leaves its scroll view behind as a stray
  subview, so the remembered selection index names the wrong card
- [x] Both panes carry a stray "Title" label above them: the panel's NSBox
  keeps the toolkit's default title instead of starting untitled
- [x] Nothing says which file the editor holds: the window title never follows
  the open file
- [x] Typed text is invisible: the editor's reset paints every character in a
  fixed near-black foreground, which a dark-mode surface cannot show
- [x] The file manager's entries are invisible on a dark surface: every widget
  that draws text with an `NSTextField` (tree cells, labels, the status bar,
  text fields, the calendar, search fields, combo boxes, password fields) is
  created without ever giving it a text colour, so it falls back to the
  toolkit's fixed default instead of one that adapts to the surface — dark
  glyphs on a dark background
- [x] The file manager's rows are still blank after the colour fix (only the
  disclosure chevron draws): the tree's view-based cell delegate was spelled
  with `NSTableView`'s row-based selector `outlineView:viewForTableColumn:row:`,
  but an `NSOutlineView` sends the item-based `outlineView:viewForTableColumn:
  item:` — AppKit never found the row-based one, fell back to cell-based
  rendering with no value source, and drew each row empty. The cell is now
  returned from the item-based selector, so icons and labels render

## 6. Themes (planned)

Make the IDE aware of the OS's default appearance and let the user switch
between named themes stored as config files under `~/.aide/themes/`, so every
surface — above all the editor — is legible in light and dark alike.

**Why.** The editor is a bare `TextArea` created with no background or
foreground of its own, so it inherits AppKit's defaults: on a dark surface the
document background reads black while the default glyph colour is dark, which
is hard to read. Nothing in the bridge can yet read or set an appearance. A
theme system gives the editor (and every surface) an explicit, appearance-aware
palette and makes the IDE follow (or override) the OS.

### 6.1 UI-lib gaps (to be added to `ui-lib-plan.md` when implemented)

- [ ] Appearance detection: read the OS's current appearance
  (`NSAppearance` / `effectiveAppearance`) and expose it as a common value
  (`Light` / `Dark`) so the IDE can follow the system.
- [ ] Appearance application: set a window's (or view's) `NSAppearance` to a
  named appearance (`Aqua` / `DarkAqua` / follow-system), so a theme can force
  light or dark regardless of the OS setting.
- [ ] Surface palette: set a text area's document background and default
  foreground from a palette (the editor's black-on-dark case), whether forced
  by a theme or adapted to the surface.

### 6.2 Theme model & storage (`ide` core + `ide-settings`)

- [ ] A theme is a named palette — id, display name, appearance
  (`system` | `light` | `dark`), editor background, editor foreground (and
  later accent / selection / gutter colours) — stored as YAML at
  `~/.aide/themes/<id>.yaml`.
- [ ] Built-in themes: `system` (follow the OS appearance), `light` and `dark`
  (force it), so the IDE is usable out of the box.
- [ ] Theme discovery: list the files under `~/.aide/themes/`; a missing or
  corrupt file falls back to the built-ins and never crashes (the same contract
  the settings store follows).
- [ ] A settings key (e.g. `theme: system`) in `~/.aide/settings.yaml` selects
  the active theme; the existing auto-reload applies a change without a restart.

### 6.3 Applying the theme (`ide` core)

- [ ] On boot and whenever the active theme changes: set each window's
  appearance and re-skin the editor (background + foreground) and the other
  surfaces from the theme's palette.
- [ ] The editor re-applies its palette on a theme change; per-span highlighting
  keeps working (a span's foreground overrides the palette for its range).
- [ ] Windows created after a theme change inherit the active theme.

### 6.4 User control

- [ ] A menu (e.g. a *Themes* submenu under *View*) listing the available
  themes with the active one marked; picking one writes the settings key and
  re-skins the live windows.