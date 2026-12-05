# Plan — Cross-OS Scala ↔ Native UI Bridge

This project exposes the native UI toolkit of each OS behind a common Scala API.
Scala calls native code through **JNI**; each OS module implements the `common`
traits. Targets: **macOS** (AppKit), **Windows** (Win32), **Linux** (GTK).

Legend: `[x]` implemented, `[ ]` not yet implemented.

## Chosen element for this session
Implementing **Button** (first and most representative control).

## 0. Foundations (not UI elements, but required)

- [x] JNI bridge scaffolding (library loading, symbol layout, build glue)
- [x] Common trait definitions (`common` module)
- [x] macOS native module skeleton (AppKit / Objective-C)
- [x] Event-callback plumbing (native → JVM dispatch)
- [x] UI-thread marshalling (all UI calls hopped to the main queue)
- [x] Scalatest harness (per-module + cross-cutting)
- [x] Example programs (one per component)
- [x] `.gitignore` for sbt / native / macOS artefacts

## 1. Window / Top-level

- [x] Window (frameless, titled, resizable) — creation, title, bounds
- [ ] Window — show / hide / close / minimise / maximise
- [ ] Window — move / resize programmatically
- [ ] Window — activation, focus, z-order
- [ ] Dialog windows (modal / modeless), alert + message boxes
- [ ] Menu bar (application menu, per-window menu)
- [ ] Menu items / separators / checkboxes / radio groups
- [ ] Pop-up / context menu on right-click
- [ ] Toolbar
- [ ] Status bar
- [ ] Tab strip / tabbed document interface
- [ ] Split pane (horizontal / vertical)
- [ ] Scrollable viewport / scroll view
- [ ] Multiple monitor / DPI awareness

## 2. Core widgets (present in AppKit, Win32, GTK)

- [x] **Button** — text, enable/disable, click event
- [ ] Label / static text (incl. multi-line, alignment)
- [ ] Text field (single-line input) + text-change event
- [ ] Text area / multi-line edit + scrolling
- [ ] Password field
- [ ] Check box — tri-state + toggle event
- [ ] Radio button + radio button group
- [ ] Combo box / drop-down (editable + non-editable)
- [ ] List box / list view — selection + selection-change event
- [ ] Slider (horizontal / vertical, tick marks) + value-change event
- [ ] Progress bar (determinate + indeterminate)
- [ ] Spin box / numeric stepper
- [ ] Date picker / time picker
- [ ] Colour chooser / colour well
- [ ] Font chooser
- [ ] File chooser (open / save dialogs)
- [ ] Folder chooser
- [ ] Toggle / switch button
- [ ] Segmented control
- [ ] Rating / star control
- [ ] Search field

## 3. Containers

- [ ] Panel / group box
- [ ] Stack / card layout
- [ ] Flow / grid layout containers
- [ ] Border / constraint layout helpers
- [ ] Scrollable content container
- [ ] Collapsible / disclosure section

## 4. Data / advanced

- [ ] Table / grid with columns and cell rendering
- [ ] Tree view (hierarchical, expand/collapse)
- [ ] Outline / expandable list
- [ ] Calendar view
- [ ] Image / icon view
- [ ] Custom drawing surface / canvas
- [ ] Rich text / web view

## 5. Interaction & events

- [x] Action / click event dispatch (native → Scala)
- [ ] Keyboard events (key down/up, shortcuts)
- [ ] Mouse events (press, release, move, drag/drop)
- [ ] Focus gained / lost
- [ ] Value/text change notifications
- [ ] Timer / periodic callback
- [ ] Accessibility hooks (labels, roles)

## 6. App lifecycle

- [ ] Application bootstrap (start/stop run loop)
- [ ] Event loop integration with Scala code
- [ ] Quit / termination handling
- [ ] Resource / native-handle disposal