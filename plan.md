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
- [x] Pop-up / context menu on right-click
- [x] Toolbar
- [x] Status bar
- [x] Tab strip / tabbed document interface
- [x] Split pane (horizontal / vertical)
- [x] Scrollable viewport / scroll view
- [x] Multiple monitor / DPI awareness

## 2. Core widgets (present in AppKit, Win32, GTK)

- [x] **Button** — text, enable/disable, visibility, bounds, click event
- [x] Label / static text (incl. multi-line, alignment)
- [x] Text field (single-line input) + text-change event
- [x] Text area / multi-line edit + scrolling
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
- [x] File chooser (open / save dialogs)
- [x] Folder chooser
- [x] Toggle / switch button
- [x] Segmented control
- [x] Rating / star control
- [x] Search field

## 3. Containers

- [x] Panel / group box
- [x] Stack / card layout
- [x] Flow / grid layout containers
- [x] Border / constraint layout helpers
- [x] Scrollable content container
- [x] Collapsible / disclosure section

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
- [x] Mouse events (press, release, move, drag/drop)
- [x] Focus gained / lost
- [x] Value/text change notifications (text field, check box + text area, radio button + group, password field, slider, spin box, date picker)
- [x] Timer / periodic callback
- [x] Accessibility hooks (labels, roles)

## 6. App lifecycle

- [x] Application bootstrap (start/stop run loop)
- [x] Event loop integration with Scala code (`runAppInteractive`)
- [x] Quit / termination handling (window-close + explicit request)
- [x] Resource / native-handle disposal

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

### Screens: no setScreen: on NSWindow
AppKit has no `setScreen:` on `NSWindow` (probe-verified — an unrecognized
selector), so a window is moved onto a screen by setting its frame within
that screen's frame; `[window screen]` tracks the frame (probe-verified), and
a fresh never-shown window resolves to the main screen. Screens are read as
an index into `[NSScreen screens]` (no handle: AppKit owns the NSScreen
objects, and this module never releases them), guarded so an out-of-range
index reads as an empty name, a zero frame, a scale of 1.0 and not-main; the
window's screen is resolved to an index in the same enumeration. A window's
`bounds` is its **content** area, not its frame — a titled window's frame
grows past the content by the title bar and borders, so placement maths must
inset the content from the target screen's frame.

### Mouse gesture handlers must not chain to super
The four pointer handlers (`mouseDown:` / `mouseUp:` / `mouseMoved:` /
`mouseDragged:`) report the gesture and consume the event; they deliberately do
NOT call `[super ...]`. Chaining was probe-verified to let the event reach
another view's handler — a press synthesised on one mouse also fired the
handler of an overlapping sibling mouse in the same window — which breaks
isolation between mice. (The keyboard's `keyDown:` super call does not re-route,
so this is specific to the mouse path.) Related: a synthesised right-mouse-down
reports `buttonNumber` 0 (the `NSEvent` factory has no button parameter), so the
button is derived from the event's TYPE, never its `buttonNumber`.

### Focus hooks fire cleanly when invoked directly
AppKit assigns first-responder status via `makeFirstResponder:`, which does not
settle headlessly: a single call can fire `becomeFirstResponder` and
`resignFirstResponder` together and `firstResponder` does not resolve (probe-
verified). The focus component's real hooks — `becomeFirstResponder` /
`resignFirstResponder` — are plain methods, so invoking one directly fires its
override synchronously with no run loop and no key window, and `super` returns
`YES` (probe-verified). The simulate helpers therefore invoke the hooks directly,
exercising the real handler rather than bypassing it.

### Calendar view: built as a composite month grid
AppKit has no calendar view (probe-verified: the `NSCalendarView` header is
absent from every SDK and the class is not registered at runtime), so the
bridge builds one from a composite widget — the same trick the rating control
uses: a container view (the handle) holding a month header (‹ / month label /
›), a row of weekday labels and a 7×6 grid of day buttons tagged with their
0-based cell index. The grid is laid out by deterministic Gregorian arithmetic
(probe-verified: no locale and no current-date dependency) — the first of the
month sits in the cell matching its weekday, weeks start on Sunday, and 42
cells cover any month — and the selected day is drawn in the pushed-on state
(`NSButtonTypePushOnPushOff`, probe-verified to persist through `setState:` +
`sendAction:`). A day click is a date change and reports through the date
picker's shared `g_dates` dispatch, carrying both the instant it replaced and
the new one; month navigation moves the display only and reports nothing.
Dates ride as epoch milliseconds, which round-trip exactly through `NSDate`.
