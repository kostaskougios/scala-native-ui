# Plan — AIDE, a plugin-based IDE in Scala 3

AIDE is a native UI IDE built on the osui Scala ↔ native UI bridge
(`common` + `macos` modules). The IDE **core** provides only the basics:
windows, the menu framework, the editor framework, project management and
the plugin host. Everything else — file management, settings, language
support — is a **plugin in its own sbt module**.

Legend: `[x]` implemented, `[ ]` not yet implemented.

Status: the module skeleton, the IDE core, the plugins, the integration
checks and every user-reported fix are complete — archived in
`ide-plan-done.md`. The open work is **§1 — themes**: making the IDE follow
the OS appearance and switch between named themes stored under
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
- [ ] A settings key (e.g. `theme: system`) in `~/.aide/settings.yaml` selects
  the active theme; the existing auto-reload applies a change without a restart.
  (Key resolution is in place — `activeTheme` reads it — the auto-reload
  subscription lands with §1.3.)

### 1.3 Applying the theme (`ide` core)

- [ ] On boot and whenever the active theme changes: set each window's
  appearance and re-skin the editor (background + foreground) and the other
  surfaces from the theme's palette.
- [ ] The editor re-applies its palette on a theme change; per-span highlighting
  keeps working (a span's foreground overrides the palette for its range).
- [ ] Windows created after a theme change inherit the active theme.

### 1.4 User control

- [ ] A menu (e.g. a *Themes* submenu under *View*) listing the available
  themes with the active one marked; picking one writes the settings key and
  re-skins the live windows.