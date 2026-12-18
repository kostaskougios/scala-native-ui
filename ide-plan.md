# Plan — AIDE, a plugin-based IDE in Scala 3

AIDE is a native UI IDE built on the osui Scala ↔ native UI bridge
(`common` + `macos` modules). The IDE **core** provides only the basics:
windows, the menu framework, the editor framework, project management and
the plugin host. Everything else — file management, settings, language
support — is a **plugin in its own sbt module**.

Legend: `[x]` implemented, `[ ]` not yet implemented.

Status: the module skeleton, the IDE core, the plugins, the integration
checks and every user-reported fix are complete — archived in
`ide-plan-done.md`. **§1 — themes** is implemented: the IDE follows the OS
appearance and switches between named themes stored under
`~/.aide/themes/`, re-skinning the editor and windows live (a final visual
pass is pending). **§2 — tabbed editors** is implemented: every opened file
holds a tab of its own — its text area, dirty flag, configuration and popup —
with the strip's selection switching documents and the theme re-skinning every
tab live. **§3 — New Theme…** is implemented.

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

## 1. Themes

Make the IDE aware of the OS's default appearance and let the user switch
between named themes stored as config files under `~/.aide/themes/`, so every
surface — above all the editor — is legible in light and dark alike.

**Why.** The editor is a bare `TextArea` created with no background or
foreground of its own, so it inherits AppKit's defaults: on a dark surface the
document background reads black while the default glyph colour is dark, which
is hard to read. Nothing in the bridge can yet read or set an appearance. A
theme system gives the editor (and every surface) an explicit, appearance-aware
palette and makes the IDE follow (or override) the OS.

### 1.1 UI-lib gaps (added to `ui-lib-plan.md`, implemented in `common` + `macos`)

- [x] Appearance detection: read the OS's current appearance
  (`NSAppearance` / `effectiveAppearance`) and expose it as a common value
  (`Light` / `Dark`) so the IDE can follow the system.
- [x] Appearance application: set a window's (or view's) `NSAppearance` to a
  named appearance (`Aqua` / `DarkAqua` / follow-system), so a theme can force
  light or dark regardless of the OS setting.
- [x] Surface palette: set a text area's document background and default
  foreground from a palette (the editor's black-on-dark case), whether forced
  by a theme or adapted to the surface.

### 1.2 Theme model & storage (`ide` core + `ide-settings`)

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

### 1.3 Applying the theme (`ide` core)

- [x] On boot and whenever the active theme changes: set each window's
  appearance and re-skin the editor (background + foreground) and the other
  surfaces from the theme's palette.
- [x] The editor re-applies its palette on a theme change; per-span highlighting
  keeps working (a span's foreground overrides the palette for its range).
- [x] Windows created after a theme change inherit the active theme.

### 1.4 User control

- [x] A menu (e.g. a *Themes* submenu under *View*) listing the available
  themes with the active one marked; picking one writes the settings key and
  re-skins the live windows.

## 2. Tabbed editors

Every open file gets a tab of its own: clicking an XML file in the tree opens
a new editor tab holding it, opening a text file opens another one, and the
tabs switch the document between them — instead of the single editor per
window that a second open replaces after a discard confirmation.

**Why.** The window carries one `FileEditor`, so opening a second file has to
confirm over the first: an IDE needs every open document side by side,
switchable at a glance. The bridge already has both halves of the widget — a
`TabStrip` for the labels and a `Stack` for the cards — so there is no UI-lib
gap to close first.

### 2.1 The window's right pane (`ide` core)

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

### 2.2 Opening, switching and closing (`ide` core)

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

### 2.3 Themes and plugins

- [x] A theme re-skin reaches every tab of every window — each tab's palette
  and highlighting — not just one editor per window.
- [x] Plugins need no change: every open/save/close path already rides the
  host (`openFile`, `activeEditor`, the command registry), and a window that
  closes disposes its tabs with it.

### 2.4 Checks

- [x] Specs: opening files creates and reuses tabs, the strip's selection
  switches the document, closing a tab selects its neighbour, the title
  follows the active tab, and a re-skin reaches every tab.
- [x] End-to-end: open a `.csv` and a `.xml` file — two tabs, each with its
  own highlighting and autocomplete — switch between them, close one.

## 3. New theme from the Themes menu

A *New Theme…* line under *View ▸ Themes* asks for a theme name, creates the
theme under `~/.aide/themes/` and opens its file in the editor, so the user
can customise the palette and save it — authoring a theme no longer means
knowing the directory, the file format and the keys by heart.

**Why.** The themes are YAML files the user can hand-edit, but nothing in the
IDE points at them. A menu line that creates the file and opens it for
editing turns the theme store into something the IDE can grow on its own.

### 3.1 Asking for the name (`ide` core)

- [x] A *New Theme…* line — separated from the theme radio group — in the
  Themes submenu.
- [x] The name is asked in a dialog — the git plugin's commit dialog's shape:
  a modeless `Dialog` carrying a label, a text field and Create / Cancel
  buttons; an empty name is reported, never a file.

### 3.2 Creating the theme file (`ide` core + `ide-settings`)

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

### 3.3 Opening it for customisation (`ide` core)

- [x] The created file opens in the editor — a tab of its own, per §2 — and
  the Themes menu re-lists so the new theme shows up; the `theme` settings
  key is not written: the user picks the theme once it reads right.

### 3.4 Checks

- [x] Specs: creating a theme writes a file the store discovers and the menu
  lists, the editor holds it, a duplicate name gets a unique id, and a
  missing store is reported.
- [x] End-to-end: *New Theme…* → name → the YAML opens in a tab → edit the
  colours → save → pick the theme from the menu → the IDE re-skins.