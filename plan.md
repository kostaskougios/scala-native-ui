# Plan — Cross-OS Scala ↔ Native UI Bridge

This project exposes the native UI toolkit of each OS behind a common Scala API.
Scala calls native code through **JNI**; each OS module implements the `common`
traits. Targets: **macOS** (AppKit), **Windows** (Win32), **Linux** (GTK).

Legend: `[x]` implemented, `[ ]` not yet implemented.

## Session log
- **Button** — DONE (native + common traits + macOS impl + 9 tests + example).
- **Label / static text** — DONE (native `NSTextField` label style + `UiLabel`
  trait + macOS impl + 11 tests + example).
- **Text field** — DONE (native editable `NSTextField` + `UiTextField` trait +
  macOS impl + 16 tests + example).

### Refactor: OS-neutral class names (DONE)
The user-facing Scala UI classes were renamed from `MacButton` / `MacWindow` /
`MacOs` (package `osui.macos`) to `Button` / `Window` / `Ui` (package `osui.ui`).
Application code now writes `osui.ui.Button` identically on every platform;
exactly one OS module is on the classpath at a time. The `osui.macos` package is
now internal: `JniBridge` (the `@native` declarations) and `NativeLoader`.

- Next up: **Check box** (tri-state + toggle event), then **Text area**.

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
- [ ] Window — hide (orderOut) / minimise / maximise
- [ ] Window — move / resize programmatically
- [ ] Window — activation, focus, z-order
- [x] Window — close/termination notification to Scala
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

- [x] **Button** — text, enable/disable, visibility, bounds, click event
- [x] Label / static text (incl. multi-line, alignment)
- [x] Text field (single-line input) + text-change event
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
- [x] Multiple listeners per widget + de-registration
- [ ] Keyboard events (key down/up, shortcuts)
- [ ] Mouse events (press, release, move, drag/drop)
- [ ] Focus gained / lost
- [ ] Value/text change notifications
- [ ] Timer / periodic callback
- [ ] Accessibility hooks (labels, roles)

## 6. App lifecycle

- [x] Application bootstrap (start/stop run loop)
- [x] Event loop integration with Scala code (`runAppInteractive`)
- [x] Quit / termination handling (window-close + explicit request)
- [ ] Resource / native-handle disposal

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

### Event routing
The native layer routes events by **native handle** and echoes the same handle
back into the Scala callback. Scala owns the handle → widget mapping and fans
one native callback out to all registered listeners.

### Build
Rebuild the dylib after touching Objective-C: `macos/build-native.sh`
(writes `macos/target/libosui_jni.dylib`).

### Package layout
`osui.common` holds the traits. `osui.ui` holds the cross-platform widget
classes (`Ui`, `Window`, `Button`, `Label`, ...) — this is the API applications
compile against. Each OS module keeps its JNI plumbing in an internal package
(`osui.macos` today) that user code never imports.

Adding a widget therefore needs: a trait in `common`, a class in `osui.ui`
plus the `@native` bindings in the internal bridge, and matching JNI symbols in
`macos/src/osui_jni.h` / `macos/src/osui_macos.m`.

### AppKit maxLines
`setMaximumNumberOfLines:` clamps `0` up to `1`, so "unlimited" has to be
written as `NSNotFound` — which `maximumNumberOfLines` then reports back as
`NSNotFound`. `osui_label_apply_lines` normalises both directions so Scala
sees `0` for unlimited.

### Alignment over JNI
`osui.common.Alignment` carries a stable `jniValue` (0=start, 1=center,
2=end) decoded with `Alignment.fromJni`, so OS modules map one integer instead
of each exposing its own native enum.
