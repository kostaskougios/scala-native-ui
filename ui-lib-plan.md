# Plan — Cross-OS Scala ↔ Native UI Bridge

This project exposes the native UI toolkit of each OS behind a common Scala API.
Scala calls native code through **JNI**; each OS module implements the `common`
traits. Targets: **macOS** (AppKit), **Windows** (Win32), **Linux** (GTK).

Legend: `[x]` implemented, `[ ]` not yet implemented.

## 0. Foundations (not UI elements, but required)

- [x] JNI bridge scaffolding (library loading, symbol layout, build glue)
- [x] Common trait definitions (`common` module)
- [x] macOS native module skeleton (AppKit / Objective-C)
- [x] Event-callback plumbing (native → JVM dispatch)
- [x] UI-thread marshalling (all UI calls hopped to the main queue)
- [x] Multiple widgets per window (real content-view container)
- [x] Scalatest harness (per-module + cross-cutting)
- [x] Example programs (one per component)
- [x] `.gitignore` for sbt / native / macOS artefacts

## 1. Window / Top-level

- [x] Window (titled, closable, resizable) — creation, title, bounds
- [x] Window — show / close (open, orderFront, close)
- [x] Window — hide (orderOut) / minimise / maximise
- [x] Window — move / resize programmatically
- [x] Window — activation, focus, z-order
- [x] Window — close/termination notification to Scala
- [x] Dialog windows (modal / modeless), alert + message boxes
- [x] Menu bar (application menu, per-window menu)
- [x] Menu items / separators / checkboxes / radio groups
- [x] Menu — submenu (a menu item carrying a nested menu)
- [x] Menu item — standard action (cut / copy / paste / select all / undo /
  redo via responder-chain selectors) + key equivalent
- [x] Pop-up / context menu on right-click
- [x] Toolbar
- [x] Status bar
- [x] Tab strip / tabbed document interface
- [x] Split pane (horizontal / vertical), preserving its divider position on
  resize so the trailing pane absorbs the size change
- [x] Scrollable viewport / scroll view
- [x] Multiple monitor / DPI awareness
- [x] Window appearance detection — read the appearance a window resolves to
  (the OS's current appearance while it follows the system) as a common
  `Appearance` value (`System` / `Light` / `Dark`)
- [x] Window appearance application — force `Light` / `Dark` on a window (the
  named `NSAppearance`s `Aqua` / `DarkAqua`) or follow the system again, so a
  theme can override the OS setting

## 2. Core widgets (present in AppKit, Win32, GTK)

- [x] **Button** — text, enable/disable, visibility, bounds, click event
- [x] Label / static text (incl. multi-line, alignment)
- [x] Vertical text alignment (`Top` / `Center` / `Bottom`) exposed by the common
  Scala API and bridged to the native tab-strip and tree-row label renderers
- [x] Dark-mode legibility: every widget that draws text with an `NSTextField`
  (label, tree/list cells, status bar, text field, calendar, search field,
  combo box, password field) is given a text colour that adapts to the
  surface, so glyphs never fall back to the toolkit's fixed default and vanish
  on a dark background
- [x] Text field (single-line input) + text-change event
- [x] Text area / multi-line edit + scrolling
- [x] Text area — syntax highlighting (foreground / background / font
  attributes applied to a character range)
- [x] Text area — clearing highlighting: drop the display attributes of a
  character range again (`clearHighlighting`), restoring the area's default
  drawing — a highlight must be removable without forcing a colour
- [x] Text area — surface palette: the document background and default
  foreground a theme sets (`backgroundColor` / `foregroundColor`); clearing a
  highlight restores the palette's foreground, not the toolkit's fixed default
- [x] Text area — caret position, selection range, insert-at-caret, caret
  rect in screen coordinates (for popups)
- [x] Password field
- [x] Check box — tri-state + toggle event
- [x] Radio button + radio button group
- [x] Combo box / drop-down (editable + non-editable)
- [x] List box / list view — selection + selection-change event
- [x] Slider (horizontal / vertical, tick marks) + value-change event
- [x] Progress bar (determinate + indeterminate)
- [x] Spin box / numeric stepper
- [x] Date picker / time picker
- [x] Colour chooser / colour well
- [x] Font chooser
- [x] File chooser (open dialog)
- [x] Save chooser (save dialog — `NSSavePanel`)
- [x] Folder chooser
- [x] Toggle / switch button
- [x] Segmented control
- [x] Rating / star control
- [x] Search field

## 3. Containers

- [x] Panel / group box
- [x] Stack / card layout; cards fill and follow the stack's bounds, including
  widgets created inside the stack before being adopted as cards
- [x] Flow / grid layout containers
- [x] Border / constraint layout helpers
- [x] View — autoresize mask (`Autoresize.set`): the widget's view follows its
  superview's resize (the AppKit autoresizing bits); the native walk climbs
  past clip and scroll views to the outermost view, so the caller always names
  the widget, never the intermediate views
- [x] Scrollable content container
- [x] Collapsible / disclosure section
- [x] Reparent — move a widget to another container / window after creation
- [x] Dialog — host child controls: a dialog is a container (the native layer
  already attached children to the window's content view; the gap was the
  Scala type, now `UiDialog extends UiContainer`), so a dialog frames the
  controls of the interaction it holds — a settings or commit dialog's fields

## 4. Data / advanced

- [x] Table / grid with columns and cell rendering
- [x] Tree view (hierarchical, expand/collapse)
- [x] Outline / expandable list
- [x] Calendar view — composite month grid (`NSCalendarView` absent from
  every SDK, so built from a container + month header + 42 tagged day buttons)
- [x] Image / icon view
- [x] Custom drawing surface / canvas
- [x] Rich text / web view

## 5. Interaction & events

- [x] Action / click event dispatch (native → Scala)
- [x] Multiple listeners per widget + de-registration
- [x] Keyboard events (key down/up, shortcuts)
- [x] Keyboard events on a text area (keys delivered to the text view itself)
- [x] Mouse events (press, release, move, drag/drop)
- [x] Drag sessions — a drag started on a widget carries a payload
  (`Mouse.setDragPayload`); windows are drop targets (`Window.onDrop`)
  reporting the dropped payload, and `Ui.simulateWindowDrop` exercises the
  path without a real drag
- [x] Focus gained / lost
- [x] Value/text change notifications (text field, check box + text area, radio button + group, password field, slider, spin box, date picker)
- [x] Timer / periodic callback
- [x] Tree view — item activation (double-click reports the activated node)
- [x] Accessibility hooks (labels, roles)

## 6. App lifecycle

- [x] Application bootstrap (start/stop run loop)
- [x] Event loop integration with Scala code (`runAppInteractive`)
- [x] Quit / termination handling (window-close + explicit request)
- [x] Resource / native-handle disposal
- [x] Application icon (the app's identity, set once at boot: AppKit keeps it in
  the dock tile, the window icon and the menu bar)

## Notes / gotchas

### macOS threading
On modern JDKs the Java `main` method runs on a *spawned* thread, not the
process main thread. Consequences:
1. Every AppKit call is marshalled onto GCD's main dispatch queue.
2. The event loop must run on the process main thread, so the `examples`
   project adds `-XstartOnFirstThread`. Entering the loop without it traps
   with `EXC_BREAKPOINT` in `NSUpdateCycleInitialize`.
3. `-XstartOnFirstThread` is deliberately NOT applied to the scalatest JVM —
   it conflicts with the forked test runner. Synchronous JNI tests do not
   need the event loop.

### JNI callback descriptors
A fire dispatcher resolves its callback method with `GetMethodID` using a
hand-written JNI descriptor, so the descriptor's arity must match the Scala
method exactly (one type char per parameter). A mismatch makes `GetMethodID`
return `NULL` — the fire is silently skipped (the listener never runs) — and
leaves a pending `NoSuchMethodError` that escapes uncaught on the firing
thread, which surfaces as a stray `Exception in thread "Thread-N"` rather than
a test failure. Keep each descriptor comment next to the `GetMethodID` call in
lockstep with the trait it mirrors (e.g. `KeyCallback` is
`(JLjava/lang/String;II)V`: handle, key, keycode, modifiers).

