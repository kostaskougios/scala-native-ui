# Done — AIDE, a plugin-based IDE in Scala 3 (archived)

## Follow-up fixes

- [x] Keep the remaining panel selected when closing the active panel tab, so
  closing Output leaves the File Tree visible.
- [x] Remove an empty `Panels` view when its view tab is closed.
- [x] Require an actual pointer drag before transferring a tab; small mouse
  movement during a click no longer closes or moves a view.
- [x] Convert bottom-origin window drop coordinates to the split tree's
  top-origin coordinates, so surfaces can move between uneven stacked panes.
- [x] Resolve native callbacks from the registered callback instance instead
  of `FindClass` on native-attached threads. This restores tab close, split
  drops, theme actions, document synchronization, and other native callbacks.
- [x] Track explicit window activation so View-menu actions create views in
  the window the user activated, and reconcile editor-group moves between
  panel-only and editor windows.
- [x] Apply theme fills to workspace and panel containers, including panes
  created after theme changes; derive active pane headers from the theme
  instead of a fixed blue palette.
- [x] Route AppKit termination requests, including Quit from the dock icon,
  into AIDE's normal shutdown path; forward the Dock Apple event to AppKit
  so it completes the termination after the event pump stops.
- [x] Persist explicitly closed panels and restore that state, so Output and
  Project do not reappear as new tabs after quitting and relaunching.
- [x] Restore the remembered project before rebuilding the saved File Tree
  panel content; a temp-project restart check opens XML and TXT files by
  command-line project path and verifies both remain in the restored tree.
- [x] Add the `problems` plugin module and a shared host diagnostic API so
  plugins can publish, replace and clear problems; XML edits report structural
  errors with file and line information. Every problem retains its reporting
  plugin ID, and activating a Problems row routes it back to that plugin;
  XML opens the diagnostic file and places the caret at the reported offset.
- [x] On a first launch without saved layout, place the project panels on the
  left, the editor in the larger middle pane and Problems in a bottom pane.
  Saved layouts continue to restore their saved placements.
- [x] The macOS JNI library remains an explicit native build step; native
  source changes require running `macos/build-native.sh` before launching.
- [x] Store layouts in readable `window-layout.yaml` maps and lists, without
  generated node IDs or `child.count`.
- [x] Restore saved layouts from YAML. The IDE does not read the retired
  `window-layout.properties` format.
- [x] Use SnakeYAML for settings/theme parsing and session layout loading.
- [x] Replace deprecated `NSBoxSecondary` with `NSBoxPrimary` in the native
  panel implementation.
- [x] Verify with the AIDE integration specs and `sbt test`.

Completed work, moved out of `ide-plan.md`. Original section numbers are kept
so historical references stay valid; the active plan lives in `ide-plan.md`.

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

- [x] YAML reader/writer backed by SnakeYAML; settings maps are exposed as
  dotted scalar keys while session layouts retain nested maps and sequences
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

## Completed task groups moved from `ide-plan.md`

### `ide-plan.md` — Complete window workspace restoration

- [x] Persist every IDE window's bounds, divider position, panel placement,
  editor tabs and active tab, including unsaved document contents.
- [x] Restore saved windows only after plugins have registered their panels;
  reopen the saved project and files, skip stale files safely, and place newly
  contributed panels in a sensible default window. Layout data is stored in
  `~/.aide/window-layout.yaml` using SnakeYAML.
- [x] Add tests for multiple-window restoration, detached panels, tab order
  and selection, dirty document recovery, and malformed/stale session data.

### `ide-plan.md` — Flexible detachable IDE windows

- [x] Implement flexible, detachable IDE windows. A window is a host for
  transferable UI surfaces rather than a fixed editor-plus-file-tree layout;
  each surface remains independently usable when moved.
  - [x] Define a core dockable-surface contract and registry so editors, plugin
    panels and future built-in views (Problems, Terminal, etc.) can be hosted
    by any IDE window without window code depending on their implementation.
  - [x] Give windows appropriate presentation: a detached file tree opens by
    itself, while a window receiving a document tab hosts that live tab.
  - [x] Make drag payloads identify stable surfaces and transfer the same live
    document or panel, preserving state.
    - [x] Route editor-tab drops by stable editor id.
    - [x] Start panel and tab-strip drag sessions with surface payloads.
  - [x] Support dragging a surface outside an IDE window: AppKit reports
    drag-end payloads and the host creates a dedicated window.
  - [x] Preserve live documents and registered panels during window close,
    transfer them to a survivor, and reconcile placeholder panes.
  - [x] Add focused tests for panel-only detach, tab transfer, tear-off creation,
    mixed surfaces and window-close recovery.
  - [x] Detached panels use panel-only windows.

### `ide-plan.md` — Final visual pass

- [x] Verify system, light and dark theme palettes and IDE surfaces with the
  native IDE/theme test suites and re-layout checks.

### `ide-plan.md` §1 — Themes

Make the IDE aware of the OS's default appearance and let the user switch
between named themes stored as config files under `~/.aide/themes/`, so every
surface — above all the editor — is legible in light and dark alike.

**Why.** The editor is a bare `TextArea` created with no background or
foreground of its own, so it inherits AppKit's defaults: on a dark surface the
document background reads black while the default glyph colour is dark, which
is hard to read. Nothing in the bridge can yet read or set an appearance. A
theme system gives the editor (and every surface) an explicit, appearance-aware
palette and makes the IDE follow (or override) the OS.

#### 1.1 UI-lib gaps (added to `ui-lib-plan.md`, implemented in `common` + `macos`)

- [x] Appearance detection: read the OS's current appearance
  (`NSAppearance` / `effectiveAppearance`) and expose it as a common value
  (`Light` / `Dark`) so the IDE can follow the system.
- [x] Appearance application: set a window's (or view's) `NSAppearance` to a
  named appearance (`Aqua` / `DarkAqua` / follow-system), so a theme can force
  light or dark regardless of the OS setting.
- [x] Surface palette: set a text area's document background and default
  foreground from a palette (the editor's black-on-dark case), whether forced
  by a theme or adapted to the surface.

#### 1.2 Theme model & storage (`ide` core + `ide-settings`)

- [x] A theme is a named palette — id, display name, appearance
  (`system` | `light` | `dark`), editor background, editor foreground (and
  later accent / selection / gutter colours) — stored as YAML at
  `~/.aide/themes/<id>.yaml`.
- [x] Built-in themes: `system` (follow the OS appearance), `light` and `dark`
  (force it), so the IDE is usable out of the box.
- [x] Theme discovery: list the files under `~/.aide/themes/`; a missing or
  corrupt file falls back to the built-ins and never crashes (the same contract
  the settings store follows).
- [x] A settings key (e.g. `theme: system`) in `~/.aide/settings.yaml` selects
  the active theme; the existing auto-reload applies a change without a restart.

#### 1.3 Applying the theme (`ide` core)

- [x] On boot and whenever the active theme changes: set each window's
  appearance and re-skin the editor (background + foreground) and the other
  surfaces from the theme's palette.
- [x] The editor re-applies its palette on a theme change; per-span highlighting
  keeps working (a span's foreground overrides the palette for its range).
- [x] Windows created after a theme change inherit the active theme.

#### 1.4 User control

- [x] A menu (e.g. a *Themes* submenu under *View*) listing the available
  themes with the active one marked; picking one writes the settings key and
  re-skins the live windows.

### `ide-plan.md` §2 — Tabbed editors

Every open file gets a tab of its own: clicking an XML file in the tree opens
a new editor tab holding it, opening a text file opens another one, and the
tabs switch the document between them — instead of the single editor per
window that a second open replaces after a discard confirmation.

**Why.** The window carries one `FileEditor`, so opening a second file has to
confirm over the first: an IDE needs every open document side by side,
switchable at a glance. The bridge already has both halves of the widget — a
`TabStrip` for the labels and a `Stack` for the cards — so there is no UI-lib
gap to close first.

#### 2.1 The window's right pane (`ide` core)

- [x] The right pane becomes a tab strip pinned to its top edge above a stack
  of editor cards — the same strip-and-stack pattern the left pane follows,
  both following the pane's resize — and a placeholder card ("No file open")
  while the last tab is closed, so the stack is never empty.
- [x] One `FileEditor` per tab: its own text area, dirty flag, file type
  configuration, highlighting and autocomplete popup; a tab's popup is
  dismissed when its tab is left, the popups floating over the window rather
  than over the cards.
- [x] A new window opens with one untitled document — the empty editor every
  window carried before the tabs.

#### 2.2 Opening, switching and closing (`ide` core)

- [x] Opening a file — a tree activation, *Open File…* — opens it in a new
  tab of the active window; a file already open is focused by selecting its
  existing tab, never duplicated, and a file that cannot be read leaves no
  tab behind.
- [x] *File ▸ New* opens a new untitled tab in the active window; *File ▸ New
  Window* (`cmd+shift+n`) keeps the multi-window route the old *New = new
  window* semantics provided.
- [x] *File ▸ Close File* closes the active tab — unsaved changes confirmed
  first — and selects the neighbouring tab; the title follows the active
  tab's file, as it followed the editor's.
- [x] A tab is labelled with its file's name ("Untitled" while none), marked
  while the document is dirty; the labels are rewritten only when one
  actually moves, because replacing the strip's list re-selects its first tab.
- [x] Save, Save As…, the editor actions and autocomplete keep working on the
  active tab, unchanged.

#### 2.3 Themes and plugins

- [x] A theme re-skin reaches every tab of every window — each tab's palette
  and highlighting — not just one editor per window.
- [x] Plugins need no change: every open/save/close path already rides the
  host (`openFile`, `activeEditor`, the command registry), and a window that
  closes disposes its tabs with it.

#### 2.4 Checks

- [x] Specs: opening files creates and reuses tabs, the strip's selection
  switches the document, closing a tab selects its neighbour, the title
  follows the active tab, and a re-skin reaches every tab.
- [x] End-to-end: open a `.csv` and a `.xml` file — two tabs, each with its
  own highlighting and autocomplete — switch between them, close one.

### `ide-plan.md` §3 — New theme from the Themes menu

A *New Theme…* line under *View ▸ Themes* asks for a theme name, creates the
theme under `~/.aide/themes/` and opens its file in the editor, so the user
can customise the palette and save it — authoring a theme no longer means
knowing the directory, the file format and the keys by heart.

**Why.** The themes are YAML files the user can hand-edit, but nothing in the
IDE points at them. A menu line that creates the file and opens it for
editing turns the theme store into something the IDE can grow on its own.

#### 3.1 Asking for the name (`ide` core)

- [x] A *New Theme…* line — separated from the theme radio group — in the
  Themes submenu.
- [x] The name is asked in a dialog — the git plugin's commit dialog's shape:
  a modeless `Dialog` carrying a label, a text field and Create / Cancel
  buttons; an empty name is reported, never a file.

#### 3.2 Creating the theme file (`ide` core + `ide-settings`)

- [x] The `ThemeStore` SPI gains a creation method — the storage stays with
  the plugin that owns the files — writing `~/.aide/themes/<id>.yaml` and
  answering its path, or nothing when the file cannot be written (the store
  never throws).
- [x] `YamlThemeStore` implements it: the id is derived from the name
  (lower-cased, punctuation folded to `-`), made unique against the existing
  theme files and the built-ins, and the palette is seeded from the theme in
  force — hand-editable YAML that reads back through the store's own parser.
- [x] With no theme store registered (no settings plugin), the line reports
  the failure to the output panel instead of crashing.

#### 3.3 Opening it for customisation (`ide` core)

- [x] The created file opens in the editor — a tab of its own, per §2 — and
  the Themes menu re-lists so the new theme shows up; the `theme` settings
  key is not written: the user picks the theme once it reads right.

#### 3.4 Checks

- [x] Specs: creating a theme writes a file the store discovers and the menu
  lists, the editor holds it, a duplicate name gets a unique id, and a
  missing store is reported.
- [x] End-to-end: *New Theme…* → name → the YAML opens in a tab → edit the
  colours → save → pick the theme from the menu → the IDE re-skins.

### Window management — draggable dockable surfaces

- [x] Add a Window menu to create empty drop-target windows and activate open
  windows, while preserving File → New Window's existing untitled-document
  behavior.
- [x] Give every dockable panel a labeled tab that selects and drags that
  specific panel; keep editor tabs draggable and support drops on existing
  windows or tear-off to a dedicated window.
- [x] Keep the source stack showing a remaining card after a move, resize
  reparented cards to the destination stack, and verify the file tree remains
  visible and fills a newly created destination window.
- [x] Specs: Window-menu creation/activation, panel-tab payloads, file-tree
  drop into an empty window, and stack reparenting to different dimensions.
