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
- **Window tasks** — DONE (hide/show, minimise/deminimise, maximise/restore,
  move/resize, z-order raise/lower, activation/focusability, first responder;
  17 tests in `WindowSpec`).
- **Check box** — DONE (native tri-state `NSButton` switch + `UiCheckBox`
  trait + macOS impl + 17 tests + example).
- **Text area / multi-line edit** — DONE (native `NSTextView` inside an
  `NSScrollView` + `UiTextArea` trait + macOS impl + 14 tests + example).
- **Radio button + group** — DONE (native `NSButton` radio mode + per-group
  AppKit action selectors + `UiRadioButton` / `UiRadioButtonGroup` traits +
  macOS impl + 19 tests + example).
- **Password field** — DONE (native `NSSecureTextField` + `UiPasswordField`
  trait extending `UiTextField` + macOS impl + 16 tests + example; the two
  `nSimulate…Edit` test helpers' latent use-after-free fixed per the MRC
  rule below).
- **Combo box / drop-down** — DONE (native `NSComboBox` + `UiComboBox` trait +
  macOS impl + 17 tests + example; AppKit exposes no selected-index accessor so
  the index is tracked natively, and the delegate defers resolution one turn of
  the main queue — see the note below).
- **List box / list view** — DONE (native single-column `NSTableView` +
  `UiListBox` trait + macOS impl + 16 tests + example; selection events need no
  deferral — the table's `selectedRow` is settled before the delegate runs —
  but a replaced list needs an explicit silent deselect — see the note below).
- **Slider** — DONE (native `NSSlider` + `UiSlider` trait + macOS impl + 16
  tests + example; the value-change event reports the replaced and the new
  value; programmatic writes are silent but keep the remembered value in step
  — see the note below).
- **Progress bar** — DONE (native `NSProgressIndicator` + `UiProgressBar`
  trait + macOS impl + 10 tests + example; display-only, no events; the bar
  starts determinate and `setIndeterminate` pairs with the native animation —
  see the note below).
- **Spin box / numeric stepper** — DONE (native `NSStepper` + `UiSpinBox`
  trait + macOS impl + 15 tests + example; the value-change event shares the
  slider's dispatch; programmatic writes are silent but keep the remembered
  value in step — see the note below).
- **Date picker / time picker** — DONE (native `NSDatePicker` + `UiDatePicker`
  trait + macOS impl + 13 tests + example; the picked instant is carried as
  epoch millis, which round-trip exactly; the date-change event has its own
  dispatch — see the note below).
- **Colour chooser / colour well** — DONE (native `NSColorWell` + `UiColorWell`
  trait reusing the common `Rgb` + macOS impl + 13 tests + example; the colour
  is carried as sRGB components, which round-trip exactly, and `text` is its hex
  form — see the note below).
- **Font chooser** — DONE (native font panel + a button that shows the font +
  `UiFontChooser` trait reusing the common `Font` + macOS impl + 16 tests +
  example; the font is carried as family + point size, and a change arrives as
  `changeFont:` up the responder chain — see the note below).
- **File chooser** — DONE (native open panel + a button that shows the picked
  path + `UiFileChooser` trait + macOS impl + 12 tests + example; the panel is
  modal and user-driven, so a pick is routed through the same target method the
  panel's result would — see the note below).
- **Folder chooser** — DONE (the file chooser with its panel restricted to
  directories + `UiFolderChooser extends UiFileChooser` trait + macOS impl + 13
  tests + example; only creation differs, everything else is shared — see the
  note below).
- **Toggle / switch button** — DONE (native `NSSwitch` + `UiSwitchButton extends
  UiCheckBox` trait + macOS impl + 18 tests + example; a check box in all but
  appearance — bare (no title) and with no true mixed state, a Mixed write
  settling as On — see the note below).
- **Segmented control** — DONE (native `NSSegmentedControl` +
  `UiSegmentedControl` trait + macOS impl + 16 tests + example; a row of
  labelled segments of which the user picks one, sharing the selection dispatch
  with the combo box / list box — but with two AppKit traps of its own: an
  out-of-range write throws, and a re-pick re-fires, so the target bounds-checks
  and dedupes — see the note below).
- **Rating / star control** — DONE (AppKit has no dedicated rating control, so
  the bridge builds a composite: a row of star buttons in a container view +
  `UiRatingControl` trait + macOS impl + 16 tests + example; the first composite
  widget, with its own `RatingCallback` / `RatingChangeEvent` family — an
  out-of-range rating is clamped and a re-rating stays silent — see the note
  below).
- **Search field** — DONE (native `NSSearchField` + `UiSearchField extends
  UiTextField` trait + macOS impl + 18 tests + example; a text field whose
  distinctive behaviour is the submit, reusing the text field's text-change
  dispatch and the button's action dispatch — which exposed and forced the fix
  of a latent JNI bug in `osui_fire_click`, see the note below).
- **Panel / group box** — DONE (native `NSBox` + `UiPanel` / `UiGroupBox`
  traits + macOS impl + 15 tests + example; the first container, which
  generalised widget parenting so any container can adopt children — see the
  note below).
- **Stack / card layout** — DONE (native `NSStackView` + `UiStack` trait +
  macOS impl + 12 tests + example; the second container and the first with a
  selected index, which shows exactly one of its children — a *card* — at a
  time; `add` / `remove` adopt and detach cards natively and a removal
  re-syncs the shown index — see the note below).
- **Flow / grid layout containers** — DONE (native custom `NSView` flow + grid
  views + `UiFlow` / `UiGrid` traits + macOS impl + 24 tests + 2 examples; the
  third and fourth containers, and the first that *positions* its children
  rather than adopting them — a flow wraps children into rows at the
  container's width, a grid arranges them in uniform columns — see the note
  below).
- **Border layout container** — DONE (native custom `NSView` border view +
  `UiBorder` / `BorderRegion` traits + macOS impl + 14 tests + example; the
  fifth container and the first that *sizes* its children — a border places
  them into five named regions (north / south / east / west / centre), each
  region holding at most one child, and builds each region around the child's
  own remembered size — see the note below).

### Refactor: OS-neutral class names (DONE)
The user-facing Scala UI classes were renamed from `MacButton` / `MacWindow` /
`MacOs` (package `osui.macos`) to `Button` / `Window` / `Ui` (package `osui.ui`).
Application code now writes `osui.ui.Button` identically on every platform;
exactly one OS module is on the classpath at a time. The `osui.macos` package is
now internal: `JniBridge` (the `@native` declarations) and `NativeLoader`.

- Next up: **Scrollable content container** (the next container).

### Refactor: native module split (DONE)
The macOS native module — a single 9,268-line `osui_macos.m` — was split into
one translation unit per widget (`osui_<widget>.m`, 26 files) plus a shared
core: `osui_internal.h` declares the global state, the shared helpers and the
`osui_fire_*` event dispatchers (and the `OsuiTextTarget` interface the search
field subclasses), and `osui_core.m` defines them. `build-native.sh` now
compiles every `src/*.m` into the one dylib. Pure reorganisation — no
behaviour change, all 391 tests pass.

- Next up: **Scrollable content container** (the next container).
- **Scrollable content container** — DONE (native `NSScrollView` +
  `UiScroller` trait + macOS impl + 11 tests + example; the sixth container and
  the first whose content scrolls when it outgrows the visible area — the
  content is adopted as the scroll view's document view and keeps its own size,
  which is the size of the scrollable area; a scroller holds at most one piece
  of content — see the note below).

- Next up: **Collapsible / disclosure section** (the last container).
- **Collapsible / disclosure section** — DONE (native composite `NSView` with a
  disclosure header + `UiSection` trait + macOS impl + 20 tests + example; the
  seventh and last container, and the first container that *fires an event* —
  its children are shown when the section is expanded and hidden when it is
  collapsed, and clicking the header flips the state and reports through the
  check box's toggle dispatch — see the note below).

- Next up: **Table / grid with columns and cell rendering** (the first
  data / advanced element).
- **Table / grid with columns and cell rendering** — DONE (native
  multi-column `NSTableView` + `UiTable` trait + macOS impl + 18 tests +
  example; the first element of §4 and the list box's foundation generalized
  to several columns — the same value-binding data source renders one cell
  per (row, column), the column headers render in the table's default header
  view, and a pick reports through the selection dispatch the combo box, list
  box and segmented control already share — see the note below).

- Next up: **Tree view (hierarchical, expand/collapse)**.
- **Tree view (hierarchical, expand/collapse)** — DONE (native hierarchical
  `NSOutlineView` + `TreeNode` model + `UiTree` trait + macOS impl + 18 tests +
  example; the table's foundation given a hierarchy — the same value-binding
  data source renders each node's label, the hierarchy is derived from a flat
  list of (label, parent) nodes, branches expand and collapse with disclosure
  triangles, and a pick reports through the selection dispatch the combo box,
  list box, table and segmented control already share — see the note below).

- Next up: **Outline / expandable list**.
- **Outline / expandable list** — DONE (native columnar `NSBrowser` +
  `UiBrowser` trait + macOS impl + 18 tests + example; the tree's flat node
  model rendered a different way — the same `TreeNode` sequence drives it, but
  the hierarchy is shown as COLUMNS instead of an indented tree, picking a node
  reveals its children in the next column and its ancestors as a side effect,
  and the pick reports through the selection dispatch the combo box, list box,
  table, tree and segmented control already share — see the note below).

- Next up: **Image / icon view**.
- **Image / icon view** — DONE (native click-reporting `NSImageView` subclass +
  `UiImageView` trait + macOS impl + 14 tests + example; the value is the
  image's bytes kept verbatim for an exact round-trip — re-encoding a decoded
  image is not byte-stable — and the click shares the dispatch the button and
  search field already use; a plain `NSImageView` ignores the mouse, so the
  native layer subclasses it to report the click — see the note below).

- Next up: **Custom drawing surface / canvas**.
- **Custom drawing surface / canvas** — DONE (native self-painting `NSControl`
  + `CanvasCommand` shape algebra (`Line` / `Rect` / `Oval`, each with an
  `Rgb`) + `UiCanvas` trait + macOS impl + 16 tests + example; the value is
  the commands' encoded form kept verbatim for an exact round-trip — the Scala
  codec owns the format and the native layer parses it in `drawRect:` to
  paint — and a canvas carries no events of its own, it is a pure display
  surface; AppKit's deferred display never runs without a run loop (probe), so
  the test helper paints by calling `drawRect:` directly — see the note below).

- Next up: **Rich text / web view**.
- **Rich text / web view** — DONE (native `WKWebView` + `UiWebView` trait +
  macOS impl + 14 tests + example; the value is the page's HTML kept verbatim
  for an exact round-trip — WebKit exposes no synchronous "current HTML"
  accessor — and writing it also tells WebKit to load the page, fire-and-forget;
  a web view carries no events of its own here, since the page-load completion
  is an asynchronous, run-loop-driven notification that this bridge's
  synchronous, run-loop-free test model deliberately leaves out — see the note
  below).

- Next up: **Tab strip / tabbed document interface** (the first §1 item — the
  user approved probing §1's split pane and tab strip next, and implementing
  whichever verifies cleanly against the run-loop-free test model).
- **Tab strip / tabbed document interface** — DONE (native `NSTabView` +
  `UiTabStrip` trait + macOS impl + 17 tests + example; a tab strip shows exactly
  one tab — [[tabs]] are the tab labels and the selected index is a direct
  integer read straight off the tab view; the user's pick fires
  `onSelectionChanged` through the tab view's real delegate, and a programmatic
  write stays silent via the delegate's `suppressEvent` flag — the same contract
  the list box follows; because a tab strip always shows one tab, replacing the
  tab list selects the first tab and an empty list selects nothing; probe-verified
  the class is registered, the delegate fires for a user pick AND a programmatic
  selection alike, a re-pick of the already-selected tab does NOT re-fire, and an
  out-of-range `selectTabViewItemAtIndex:` raises `NSRangeException` so every
  entry point guards the index — see the note below).
- **Timer / periodic callback** — DONE (native GCD dispatch-source timer +
  `UiTimer` trait + macOS impl + 13 tests + example; the first headless element
  — no view, no geometry, no parent, a periodic callback rather than a widget —
  and the first event that fires on a thread other than the UI thread: AppKit's
  `NSTimer` only fires from a run loop, but a GCD timer is driven by GCD's own
  threads and fires without one (probe-verified), which is exactly what this
  bridge's run-loop-free test model needs; a fresh timer starts suspended,
  `start` re-arms the deadline so the first tick lands a full interval after it,
  `stop` suspends, the interval is fixed at creation and a non-positive one
  clamps to 1 ms, and the tick fires on the timer's own dispatch queue through
  its own `TickCallback` / `TickEvent` family — see the note below).
- **Accessibility hooks (labels, roles)** — DONE (native generic get/set +
  `accessibilityLabel` / `accessibilityRole` on the root `UiComponent` trait +
  macOS impl + 7 tests + example; the first cross-cutting hook — it lives on the
  root trait so *every* widget carries it, rather than on a per-widget trait —
  and the first hook whose native handle is any widget's object: the
  accessibility selectors are sent generically (guarded by `respondsToSelector:`)
  so one pair of functions serves every widget instead of one pair per widget; a
  fresh widget reports the role `"AXUnknown"` and an empty label, except a
  button, whose label AppKit derives from its title — probe-verified — and a
  write is a plain set that fires no event and leaves the widget's text
  untouched; the role rides as the plain AX role string so it round-trips
  exactly — see the note below).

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
- [ ] Dialog windows (modal / modeless), alert + message boxes
- [ ] Menu bar (application menu, per-window menu)
- [ ] Menu items / separators / checkboxes / radio groups
- [ ] Pop-up / context menu on right-click
- [ ] Toolbar
- [ ] Status bar
- [x] Tab strip / tabbed document interface
- [ ] Split pane (horizontal / vertical)
- [ ] Scrollable viewport / scroll view
- [ ] Multiple monitor / DPI awareness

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
- [ ] Calendar view — skipped: control unavailable (probe: `NSCalendarView`
  header absent from every SDK, class not registered at runtime)
- [x] Image / icon view
- [x] Custom drawing surface / canvas
- [x] Rich text / web view

## 5. Interaction & events

- [x] Action / click event dispatch (native → Scala)
- [x] Multiple listeners per widget + de-registration
- [ ] Keyboard events (key down/up, shortcuts)
- [ ] Mouse events (press, release, move, drag/drop)
- [ ] Focus gained / lost
- [x] Value/text change notifications (text field, check box + text area, radio button + group, password field, slider, spin box, date picker)
- [x] Timer / periodic callback
- [x] Accessibility hooks (labels, roles)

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

### Animated window state (miniaturise / deminiaturise)
`miniaturize:` / `deminiaturize:` are animated: the `isMiniaturized` flag only
flips once the run loop has serviced the animation, so a test JVM without an
event loop would observe the stale state. `osui_pump_until` in
`macos/src/osui_macos.m` drains the main run loop (bounded, 2 s) after issuing
the change so a following `is...` query on the same thread sees the effect.
`zoom:` (maximise) sets its flag synchronously and needs no pumping.

### Window activation is a request, not a guarantee
Recent macOS refuses to let a process launched in the background take focus:
`activateIgnoringOtherApps:` / `[NSApp activate]` are silently ignored and
`isKeyWindow` stays false (verified with a standalone AppKit probe on macOS
27). `WindowSpec` therefore asserts what the bridge controls — the window
survives `activate()` and stays visible — and does not assert `isActive`,
which is an OS policy outcome.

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

### Text area event hook
`NSTextView` is **not** an `NSControl`, so it does not post
`NSControlTextDidChangeNotification`. Its edits are observed through the
`NSTextViewDelegate` `textDidChange:` hook instead, which AppKit fires only
while the user types or pastes — a programmatic `setString:` does **not** fire
it (verified against the SDK and a standalone probe), so programmatic writes
stay silent with no extra guarding, matching the text field contract. The area
shares the text field's callback registration table and `TextChangeCallback`
contract: it reports the same `ValueChangeEvent`. Geometry/visibility live on
the enclosing `NSScrollView` (the widget on screen); the native handle is the
text view.

### MRC: never hold a raw pointer to `lastValue` across its setter
The native module is compiled **without ARC**. The text-change observers'
`lastValue` is a `(copy)` property whose synthesized setter runs
`[_lastValue release]; _lastValue = [value copy];`. The hook used to do:

    NSString *previous = self.lastValue;   // raw pointer to the ivar
    self.lastValue = current;              // setter RELEASES that very object
    osui_fire_text_change(handle, previous, current);   // ...then messages it

— a use-after-free: `previous` dangled the instant the setter ran and the next
line messaged freed memory. That was the crash when the user first typed into
the text area (the text field carried the same latent bug). The fix keeps a
reference that outlives the setter:

    NSString *previous = self.lastValue ? [[self.lastValue copy] autorelease] : @"";

Rule for this module: any `(copy)`/`retain` property read into a local and then
reassigned must be retained (or copied + autoreleased) first, because the
setter releases the old value. Note the UAF is not reliably reproducible from a
test — a freed block that happens not to be reused reads back the stale value —
so `TextAreaSpec` exercises the real `insertText:` path for behaviour, not as a
deterministic UAF guard. The same latent pattern also sat in the
`nSimulateTextFieldEdit` / `nSimulateTextAreaEdit` test helpers (they read
`lastValue` into a bare local and then reassigned it); both were fixed with the
copy + autorelease rule when the password field was added.

### Emoji over JNI (known limitation)
Native→Java strings go through `NewStringUTF`, i.e. *modified* UTF-8:
supplementary-plane characters (emoji above U+FFFF, e.g. 🎉) do not survive the
round-trip and come back empty. Specs therefore stick to BMP characters (as
`TextFieldSpec` does) until the conversion is upgraded to UTF-16 (`NewString`).

### Radio groups over JNI
AppKit groups `NSButton`s in radio mode *natively*: buttons sharing a
superview AND an action selector form one mutually exclusive group, and
selecting one clears the others — even for a programmatic `setState:`
(verified with standalone AppKit probes; the action's target is NOT part of
the grouping key). Consequences for the bridge:

1. Every native group registers its own dynamically named action selector
   (`sel_registerName` + `class_addMethod` on the shared target class), so
   several groups can live in one window without interfering — there is no
   group-count limit.
2. The native layer never clears members itself: AppKit does, and the
   targets' remembered "previous state" is re-synced afterwards
   (`syncMemberStates`) so the next event never reports a stale old value.
3. A member cleared by the exclusivity fires no event of its own — only the
   button the user acted on reports one; the group reports the move once via
   `SelectionChangeEvent`, deduplicated so re-clicking the selected member
   stays silent.
4. `performClick:` drives the real click path (state change, exclusivity,
   action dispatch) without a live event loop, so `Ui.simulateRadioClick`
   exercises it for genuine rather than reproduced.

### Combo box selection: two AppKit traps, deferred resolution
`NSComboBox` has **no selected-index accessor**, so the index is tracked by the
widget's delegate (`OsuiComboTarget`). Two AppKit behaviours make a synchronous
read impossible (both verified with standalone probes):

1. `comboBoxSelectionDidChange:` is delivered as the
   `NSComboBoxSelectionDidChangeNotification` **itself**, not the combo box, so
   the argument must never be messaged as one — the target operates on the combo
   box it owns (via its stored handle) and ignores `sender`.
2. The notification is posted **before** AppKit writes the new selection into
   `stringValue`, so resolving the index right in the delegate reads the stale
   (empty) value and reports `-1`.

The delegate therefore defers resolution one turn of the main queue
(`dispatch_async`), by which point `stringValue` is settled. To keep the event
observable **synchronously** (as every other widget's event is), the delegate
counts in-flight resolutions in `g_pending_selections` and
`nSimulateComboBoxSelect` drains on that count — bounded (1 s) and off the main
thread only, where draining cannot deadlock the queue. Programmatic writes stay
silent via the `suppressEvent` flag (AppKit fires the delegate even for
`selectItemAtIndex:`), and `nComboBoxSetSelectedIndex` records the index
directly, so the silent path never touches the deferred machinery.

### List box: no deferral, but an explicit silent deselect
AppKit has no dedicated list-box control; a single-column `NSTableView`
(`OsuiListBoxTarget`, the table's data source AND delegate) is the idiomatic
equivalent and the foundation the table/grid item will build on. Three
behaviours, all verified with standalone probes:

1. `tableViewSelectionDidChange:` is delivered as the notification itself (the
   table view is its `object`) — like the combo box, the argument must not be
   messaged as the table. But unlike the combo box, `selectedRow` is **already
   settled** when the delegate runs, so the index is read synchronously: no
   deferral, no pending count, and `Ui.simulateListBoxSelect` observes the
   event before the JNI call returns.
2. `reloadData` **keeps** the selection when the selected row is still in range
   (it only drops it when the row falls off the end), so `nListBoxSetItems`
   deselects explicitly after the reload — wrapped in `suppressEvent` because
   `deselectAll:` drives the delegate too.
3. The table is an `NSControl`, so `setEnabled:`/`isEnabled` round-trip on the
   control itself (no remembered flag as the text views need); a disabled table
   silently refuses selection, which the specs therefore never exercise.

Re-picking the already-selected row fires nothing (AppKit dedupes), matching
the combo box's silent re-pick; out-of-range indices are ignored by the bridge.

### Slider: the action is the event, and the remembered value
An `NSSlider` reports value changes only through its target/action mechanism:
AppKit sends the action when the user moves the knob, and **never** for a
programmatic `setDoubleValue:` (verified with a standalone probe). The bridge
therefore keeps an `OsuiSliderTarget` as the control's action target; its
`osuiSliderAction:` is the real AppKit action method, and it remembers the
last value so the event can carry both the replaced and the new one.
Consequences:

1. Programmatic writes (`value = ...`) are silent by default — no suppression
   flag is needed — but every write path (`setValue`, `setMinValue`,
   `setMaxValue`, and the text round-trip) re-syncs `lastValue` to whatever the
   control now holds, so the next user move never reports a stale "old".
2. An out-of-range write is **clamped** by AppKit into the range, not ignored —
   the behaviour every OS toolkit gives a slider, unlike the combo box / list
   box, which ignore out-of-range indices.
3. There is no headless "drag the knob" API, so `Ui.simulateSliderChange` sets
   the value through the real control and then sends the slider's real action
   to its real target — the same method AppKit sends — and the whole path is
   synchronous, so the caller observes the event before the JNI call returns.
4. The SDK exposes orientation as `vertical` (`isVertical` / `setVertical:`),
   not the old `orientation` / `setOrientation:` pair, which no longer exists;
   tick marks are visual only — they do not clamp programmatic values unless
   `allowsTickMarkValuesOnly` is on, which the bridge leaves off.

### Progress bar: display-only, and two AppKit surprises
`NSProgressIndicator` is the display half of a task, so the bridge gives it no
events and no simulate helper. Two AppKit behaviours (both verified with
standalone probes) shape the macOS module:

1. **It is an `NSView`, not an `NSControl`** — it has no native enabled state.
   The user's enabled intent is therefore remembered on a target and
   round-tripped (the same trick the text views use for their switches), with
   no native switch to apply it to.
2. **A freshly created indicator is indeterminate by default.** The bridge
   creates it determinate — the common case, and what makes `value` meaningful
   from the start — and pairs `setIndeterminate:` with `startAnimation:` /
   `stopAnimation:` so an indeterminate bar actually shows motion. Both
   animation calls are safe with no run loop, and an un-stopped animation
   thread does not keep the process alive (so the forked test JVM exits
   cleanly even if a test leaves a bar animating).

Like the slider, an out-of-range write is clamped into the range by AppKit, not
ignored; unlike the slider, there is no remembered value to keep in step,
because nothing ever reads an "old" value.

### Spin box: the slider's action machinery, reused
An `NSStepper` is an `NSControl` that reports value changes through its
target/action mechanism exactly like the slider — AppKit sends the action when
the user steps the value and never for a programmatic `setDoubleValue:`
(verified with a standalone probe). The bridge therefore reuses the slider's
whole pattern: an `OsuiSpinBoxTarget` as the real action target, a remembered
`lastValue` that every write path (value, min, max, text) re-syncs so the next
user step never reports a stale "old", and the shared `g_values` registration
table and `osui_fire_value_change` dispatch — a spin box reports the same
`NumericChangeEvent` as a slider, so both route through one dispatch.
`Ui.simulateSpinBoxChange` sets the value through the real control and sends
the real action to the real target; the path is synchronous. Notes: the
control's own defaults are odd (max 59, `valueWraps` on) but the bridge never
depends on them; `valueWraps` only affects user steps (a programmatic
out-of-range write is clamped even when wrapping is on), and the bridge leaves
it at the native default.

### Date picker: the instant is epoch millis, with its own dispatch
An `NSDatePicker` is an `NSControl` that reports changes through its
target/action mechanism exactly like the slider and spin box — AppKit sends the
action when the user picks an instant and never for a programmatic
`setDateValue:` (verified with a standalone probe). The bridge keeps the same
pattern: an `OsuiDatePickerTarget` as the real action target and a remembered
`lastMillis` that every write path re-syncs so the next user pick never reports
a stale "old".

The picked instant is carried as **epoch milliseconds**, not a wall-clock
date: a calendar date depends on the picker's calendar and time zone, whereas
millis are unambiguous. The millis ↔ `NSDate` conversion round-trips exactly
(verified with a standalone probe across the epoch, the Apple reference date,
sub-second and negative instants), so the spec's `dateValue = X; dateValue
shouldBe X` is deterministic. The date-change dispatch is separate from the
slider's value dispatch (the payload is a `Long`, not a `Double`): its own
`g_dates` table, `osui_fire_date_change` and `DateCallback.onValueChanged(JJ)V`.
`Ui.simulateDatePickerChange` sets the value through the real control and sends
the real action to the real target; the path is synchronous.

### Colour well: sRGB components in, hex out
An `NSColorWell` is an `NSControl` that reports colour changes through its
target/action mechanism exactly like the slider, spin box and date picker —
AppKit sends the action when the user changes the colour and never for a
programmatic `setColor:` (verified with a standalone probe). The bridge keeps
the same pattern: an `OsuiColorWellTarget` as the real action target and a
remembered colour (its four sRGB components) that every write path re-syncs so
the next user change never reports a stale "old".

The colour is carried as its **sRGB components** (red, green, blue, alpha), each
in the `0.0`–`1.0` range, reusing the common `Rgb` type rather than inventing a
new one; they round-trip exactly (verified with a standalone probe), so the
spec's `color = X; color shouldBe X` is deterministic. The colour-change
dispatch is separate from the other dispatches because the payload is two
colours: its own `g_colors` table, `osui_fire_color_change` and
`ColorCallback.onColorChanged([D[D)V`, each colour a 4-element
`jdoubleArray`.

`Ui.simulateColorWellChange` sets the colour through the real control and sends
the real action to the real target; the path is synchronous. `text` is the
colour's **hex** form (`#RRGGBBAA`, 8-bit sRGB): a colour well's human-readable
value is a hex colour, and the 8-bit rounding is inherent to that form — the
`color` property itself stays full-precision.

### Font chooser: a panel, not a control — two objects, one widget
AppKit has no embedded font control: the font chooser is the **shared font
panel**, and a change arrives as `changeFont:` propagated up the responder
chain, carrying the `NSFontManager` whose `selectedFont` is the new font. The
bridge therefore pairs two native objects behind one `jlong` handle:

* `OsuiFontChooserButton` — the visible control (an `NSButton`). It shows the
  current family, opens the panel when clicked, and conforms to `NSFontChanging`
  so AppKit delivers `changeFont:` to it; it hands the sender to its target.
* `OsuiFontChooserTarget` — owns the font (family + size) so the next change can
  report the font it replaced, and fires the Scala callback. Its
  `osuiHandleFontChangeFromManager:` reads the new font off the sender's
  `selectedFont` — exactly what a real panel pick delivers.

The font is carried as its **family** (a string) and **point size** (a double),
reusing the common `Font` type rather than inventing a new one; both survive the
font manager's `convertFont:toFamily:` exactly for real families (verified with
standalone probes; an unknown family falls back to the system font). The font
panel is global, so the chooser starts with the app's current `selectedFont`
(nil before anything has set one). `text` is `"<family> <size>"`, parsed back by
splitting on the last space so families may contain spaces. `Ui.simulateFontChooserChange`
sets the font the panel would show and sends the real change handler the real
sender it would receive; the path is synchronous.

### File chooser: a modal panel, routed through the same target method
AppKit has no embedded file-chooser control either: the chooser is the **open
panel**, opened on demand. The bridge pairs two native objects behind one
handle, the same shape as the font chooser: the visible control (an `NSButton`
that shows the picked path, or a `Choose...` placeholder while nothing has been
picked) and `OsuiFileChooserTarget` (which owns the picked path and fires the
Scala callback).

The panel is modal and driven by the user, so a real pick cannot be exercised
headlessly — `NSOpenPanel.runModal` would block with no one to answer it. The
bridge therefore routes a pick through `osuiHandleChosenPath:`, the same target
method the panel's result would call: `Ui.simulateFileChooserChange` sets the
path and sends that method, so registration and dispatch are genuinely exercised
and the caller observes the event synchronously. `showChooser` opens the real
panel (best-effort; never called by the specs). A programmatic write
(`path = ...` / `text = ...`) updates the path silently. The path is carried as
a plain string and round-trips exactly for ASCII; the module's known
`NewStringUTF` limitation for supplementary-plane characters applies to paths
too.

### Folder chooser: the file chooser with its panel restricted to directories
A folder chooser is a file chooser whose open panel picks directories instead of
files, so the bridge shares everything but creation: `UiFolderChooser extends
UiFileChooser` (the same path, the same `FileChosenEvent` and `FileCallback`, the
same `showChooser`), and the native `OsuiFileChooserTarget` gains a `foldersOnly`
flag that `osuiOpenChooser:` reads to set `canChooseFiles` /
`canChooseDirectories`. Only `nFolderChooserCreate` is new; the folder chooser
reuses the file chooser's path / enabled / visibility / bounds / callback /
simulate JNI. The specs verify the shared behaviour and that a folder chooser and
a file chooser in one window keep their events separate.

### Switch button: a check box in all but appearance — with one SDK surprise
An `NSSwitch` is an `NSControl` (not an `NSButton`), so it gets its own action
target (`OsuiSwitchTarget`) — the check box's `OsuiCheckTarget` messages its
handle as an `NSButton` and cannot be reused — but it reports the same on/off
state through the same toggle dispatch: `UiSwitchButton extends UiCheckBox`, the
shared `g_toggles` table, `osui_fire_toggle` and `ToggleCallback`, so a switch
and a check box in one window keep their events separate by native handle. Two
differences from the check box, both by design:

1. **Bare switch**: an `NSSwitch` carries no title, so `text` is always the
   empty string and writing it does nothing.
2. **No true mixed state**: the SDK *keeps* a `Mixed` write as-is (discovered
   by the spec: a Mixed write read back as Mixed), but the control can only
   represent Off/On and `supportsMixedState` is false, so the bridge settles a
   Mixed write as On — the ticked side — in
   `nSwitchButtonSetState`. A programmatic write re-syncs the remembered state
   to what the control now holds, so the next real toggle never reports a stale
   "previous".

`Ui.simulateSwitchButtonToggle` flips the state through the real control and
sends the real action to the real target; the path is synchronous.

### Segmented control: two AppKit traps, both handled natively
An `NSSegmentedControl` is an `NSControl` that reports its pick through the
target/action mechanism exactly like the slider, spin box and switch button —
AppKit sends the action when the user picks a segment and never for a
programmatic `setSelectedSegment:` (verified with a standalone probe), so
programmatic writes are silent by default. The bridge gives it an
`OsuiSegmentedTarget` as the real action target and shares the combo box / list
box selection dispatch (`g_selections`, `osui_fire_selection`, `SelectionCallback`),
because a segmented control reports the same `SelectionChangeEvent`. Two AppKit
behaviours (both verified with standalone probes) shape the macOS module:

1. **An out-of-range `setSelectedSegment:` throws `NSRangeException` and crashes
   the process** — unlike the slider's clamp or the combo box's silent ignore,
   AppKit traps. Every write path therefore bounds-checks and ignores an
   out-of-range index, the behaviour the combo box / list box / radio group
   already follow.
2. **A re-pick of the already-selected segment re-fires the action** — unlike the
   combo box / list box, whose controls dedupe natively. The target therefore
   remembers the selection (`lastSelected`) and only reports a change: a re-pick
   stays silent, matching every other selection widget's contract. Every write
   path keeps that memory in step, so the next real pick never reports a stale
   "previous".

`setSegments:` rebuilds the list by clearing the selection first (while the
current count is still valid, so resizing can never land on a stale selection),
resizing the count, and setting the labels; a replaced list starts with nothing
selected, the same contract the list box follows. `Ui.simulateSegmentedControlSelect`
moves the control through the real control and sends the real action to the real
target; the path is synchronous.

### Rating / star control: the first composite — AppKit has no rating control
AppKit has **no dedicated rating control** (there is no `NSRatingControl`; the
nearest native widget, `NSLevelIndicator`, is a level indicator, not stars), so
the bridge builds one as its first **composite**: a container `NSView` holding a
row of star `NSButton`s. The container is the widget on screen (geometry and
visibility apply to it); each star reports its own click through the
target/action mechanism. `OsuiRatingTarget` owns the stars and the remembered
rating, fires the Scala callback when the user rates, and repaints the stars
(the first `rating` lit, the rest not). Three behaviours (verified with a
standalone probe) shape the module:

1. **The container is a plain `NSView`, which has no native disabled state**, so
   the user's enabled intent is applied to every star and remembered on the
   target — the same trick the progress bar uses for its switch.
2. **A star's click is identified by the star's `tag`** (its 0-based index), so
   one action method (`starClicked:`) serves every star: the rating is the tag
   + 1.
3. **A re-rating of the same value reports nothing**: the target remembers the
   rating and only reports a change, matching every other stateful widget's
   "a programmatic write / re-pick stays silent" contract.

The rating is carried as an Int (0 = unrated, `1..maxRating` = that many stars
lit) through its **own** `RatingCallback` / `RatingChangeEvent` family — a
rating is neither a toggle nor a selection, so it routes through its own
dispatch rather than borrowing one. `maxRating` is fixed at creation, so the
Scala class carries it on the instance rather than reading it back. An
out-of-range `rating = ...` is **clamped** into `0..maxRating` (the behaviour
every OS toolkit gives a rating control, unlike the combo box / list box, which
ignore an out-of-range index). `Ui.simulateRatingChange` sends the star's real
action to its real target — the same method AppKit sends when the user clicks a
star — so registration and dispatch are genuinely exercised; the path is
synchronous.

### Search field: a text field plus a submit — and a latent JNI trap it exposed
An `NSSearchField` is an `NSTextField`, so the search field is the text field
machinery plus its distinctive behaviour: the user submits what they typed
(presses Return). `UiSearchField extends UiTextField` (the same text surface and
the same `ValueChangeEvent` text-change event, routed through the text field's
shared `g_texts` / `TextChangeCallback` dispatch), plus an `onSearch` submit
routed through the button's shared `g_cbs` / `ActionCallback` dispatch. The
native `OsuiSearchTarget` plays two roles — the text-change observer (inherited
from `OsuiTextTarget`) and the control's action target (its `fire:` method, which
AppKit sends on submit). `Ui.simulateSearchFieldEdit` /
`Ui.simulateSearchFieldSearch` drive both real paths synchronously.

**The latent JNI trap it exposed.** Wiring the search field's submit through the
button's `ActionCallback` dispatch crashed the whole test JVM with
`-[NSSearchField title]: unrecognized selector`. The cause was in `osui_fire_click`
itself, not the search field: it looked its `onClick` methodID up from the
callback's **runtime class** (`cls ? cls : ...`) and cached that one methodID in
a `static`. Every button shares a single anonymous `ActionCallback` class, so
the cached methodID was always valid for a button — but the search field's
callback is a *different* anonymous class, and invoking it with a methodID taken
from the button's class is invalid JNI: it dispatched into `nButtonGetTitle`
against an `NSSearchField` and trapped. Every other fire function (`osui_fire_text_change`,
`osui_fire_toggle`, `osui_fire_selection`, …) already looks its methodID up from
the callback's **interface**, which is valid for every implementation and
dispatches virtually — that is why the shared dispatch had worked for every
widget until a *second* widget type joined the action dispatch. The fix makes
`osui_fire_click` look its methodID up from the `ActionCallback` interface like
all the others. Rule for this module: a fire function must take its methodID
from the callback's interface, never from one callback's runtime class.

### Core widgets are complete
With the search field, every widget in section 2 is implemented. The next
elements are the section 3 containers, starting with the panel / group box.

### Panel / group box: the first container — generalised parenting
The panel is the first container: a plain `NSBox` placed inside a window that
adopts child widgets as subviews; the group box is the same `NSBox` whose border
carries a title. Making a container a real parent required generalising the
parenting mechanism. Previously every widget's `create` took `parent: Window`
and the native `osui_attach_view` always attached to the window's content view.
Now `UiContainer` exposes the native handle and the widget `create` methods take
`parent: UiContainer`, so a widget can be parented into a window *or* into a
panel / group box; the native `osui_attach_view` branches on the parent's type
(window → its content view, view → a subview), and the radio group — whose
members' shared superview is AppKit's grouping key — reads the same container
view. Two AppKit facts shape the module: the `NSBox` is an `NSView`, not an
`NSControl`, so it has no native disabled state and the enabled intent is
remembered on a target (the progress bar's trick); and an untitled frame needs
the deprecated `NSBoxSecondary` box type — the only way to get one, so the
deprecation warning is benign and left in place.

### Stack / card layout: the second container — and the first with a selection
A stack is a container that shows exactly one of its children — a *card* — at a
time. The native counterpart is an `NSStackView`: the stack adopts each card as
an *arranged subview* and shows exactly one of them (the rest are hidden), with
spacing and edge insets zeroed so the shown card fills the stack. Like the panel,
the `NSStackView` is an `NSView`, not an `NSControl`, so it has no native
disabled state and the enabled intent is remembered on a target; and — like the
combo box, whose selected index AppKit also does not expose — the shown index is
tracked natively on that target (`OsuiStackTarget`), because a stack view has no
selection accessor of its own.

Three decisions shape the macOS module:

1. **A card joins the stack through `add`, which adopts it natively.** The common
   `UiContainer.add` / `remove` were bookkeeping-only for the panel; a stack makes
   them real, because its selected index is positional and the Scala child list
   and the native arranged-subview list must stay in step. `add` parents the card
   into the stack (re-parenting it from wherever it was created) and hides it;
   `remove` detaches it and re-syncs the shown index. This required lifting
   `nativeHandle` from `UiContainer` up to `UiComponent`, so a stack can read any
   child's native handle to adopt or detach it.
2. **A fresh stack shows no card, an out-of-range index is ignored, and a re-pick
   is a no-op.** `selectedIndex` starts at `-1`; writing an index outside
   `0..cardCount-1` is ignored (the same contract the combo box / list box /
   segmented control follow), and re-picking the shown card changes nothing.
   Switching is a layout action, so — like the panel — the stack fires no events
   of its own and a programmatic write is silent.
3. **A removal re-syncs the shown index.** Removing the shown card leaves no card
   shown (`selectedIndex` becomes `-1`); removing a card *before* the shown one
   shifts the shown index down by one, so the shown card stays shown. The native
   `nStackRemoveCard` does this re-sync, so the Scala child list and the native
   index never drift apart.

`UiStack.selected` is a concrete trait method (it only needs `selectedIndex` and
`children`), so every OS module gets it for free. There is no simulate helper:
with no events, there is no event path to drive.

**Auto Layout gotcha (found after the first commit):** `NSStackView` is an Auto
Layout container and *ignores a card's frame*, so a plain `NSBox` card adopted as
an arranged subview collapsed to its ~38×22 intrinsic content size — switching
`selectedIndex` toggled `isHidden` on three tiny identical boxes with no visible
effect. (The StackSpec tests only check the `isHidden` flag, not the rendered
size, so they did not catch it.) The fix: when a card is adopted it is given
explicit width/height constraints equal to the stack's, so it fills the stack and
follows it on resize; `NSLayoutConstraint` holds its items with `assign` (not
retain), so the constraints are stored on the card via an associated object and
released on removal — no retain cycle. Lesson: any future container backed by an
Auto Layout view must give its children explicit size constraints, not a frame.

### Flow / grid layout: the first containers that *position* their children
AppKit has **no built-in flow or grid layout view** (`NSStackView` lays a single
row/column out, not a wrapping flow or a uniform grid), so the bridge provides
both as custom `NSView` subclasses — `OsuiFlowView` and `OsuiGridView` — that
position their own subviews. Unlike the panel / group box / stack, which *adopt*
children, the flow / grid only *position* them: every child keeps its own size
and the container never resizes it. Four decisions shape the macOS module:

1. **Layout runs wherever the geometry can change, so it is deterministic with
   and without an event loop.** Each view overrides `addSubview:` (a child created
   with the container as its parent is laid out immediately, via
   `osui_attach_view`) and the mutating JNI calls (add / remove / bounds /
   spacing / columns) each re-run the layout. The layout is idempotent, so the
   passes can overlap harmlessly. A test JVM without an event loop never triggers
   an AppKit layout pass, so these explicit triggers are what the specs observe.
2. **Coordinates: AppKit's origin is the bottom-left and y grows upwards, so rows
   are placed from the top edge downwards.** A flow's row is as tall as its
   tallest child and its children are top-aligned within it; a wrapped row drops
   the row top by `(rowHeight + spacing)`. A grid's cells are uniform — each as
   large as the largest child — and a child is placed at the top-left of its
   cell, so a smaller child leaves space beneath it inside the cell.
3. **A wrap / re-layout is silent.** Like the other containers, the flow / grid
   fire no events of their own — laying children out is a layout action, not a
   user gesture — and a programmatic write (`spacing_=` / `columns_=`) is silent.
   The event handling an example shows belongs to the *children* (buttons the
   flow / grid lay out), not to the container.
4. **`add` / `remove` are real, like the stack's.** The flow / grid adopt a child
   natively (`removeFromSuperview` + `addSubview`, so a child created in one
   container can be moved into another) and re-lay out; `add` is a no-op for a
   child that is already a subview. `enabled` is the user intent remembered on
   the view (the `NSView` is not an `NSControl`, so it has no native disabled
   state — the panel / stack / progress bar trick). A grid's `columns` is clamped
   to at least 1 (a grid with no columns has nowhere to put a child).

### Border layout: the first container that *sizes* its children
AppKit has no built-in border layout view (like the flow / grid), so the bridge
provides one as a custom `NSView` subclass — `OsuiBorderView` — that places its
children into five named regions around the edges of the container: north (the
top edge), south (the bottom edge), east (the right edge), west (the left edge)
and centre (the middle). Each region holds **at most one child**: adding a child
to a region that already holds one removes the child already there (Swing's
`BorderLayout` semantics, which the user chose over the alternative reading of
this plan item as a constraint-solver helper). Four decisions shape the module:

1. **A border sizes its children — the point of a border layout.** Unlike the
   flow / grid, which only position their children, a border resizes them to the
   region they occupy: north and south span the full width at the child's own
   height, east and west take the child's own width at the full height of the
   band left between north and south, and centre fills whatever is left over.
   `spacing` is the gap between two adjacent regions, on both axes.
2. **Because the layout resizes its children, a re-layout must not read back an
   already-resized frame.** Each child's own size (its bounds the first time the
   border sees it) is **remembered on the child** via an associated object
   (`kOsuiBorderPrefSizeKey`, an `NSValue` wrapping `NSSize`), recorded at the
   top of every layout pass — *before* any `setFrame` in that pass — so a later
   re-layout builds the regions around the remembered size, not a frame a
   previous layout already resized. This is safe because `nButtonCreate` (and
   friends) set the frame via `initWithFrame:` *before* `osui_attach_view`, so
   the first pass sees the creation bounds. The region each child occupies is
   stored on the child via a second associated object (`kOsuiBorderRegionKey`,
   an `NSNumber`), defaulting to centre when unset — the same
   associated-object precedent the stack's fill constraints set.
3. **Layout runs wherever the geometry can change, and is idempotent** — the
   `addSubview:` override and the mutating JNI calls (add / remove / bounds /
   spacing) each re-run it, so it is deterministic with and without an event
   loop (the flow / grid's trick; a test JVM has no event loop, so these
   explicit triggers are what the specs observe). Coordinates are as for the
   flow: AppKit's origin is the bottom-left and y grows upwards, so north is the
   top edge and south the bottom.
4. **`regionOf` is answered from the Scala-side `regions` map, not a JNI call.**
   The border keeps a Scala `kids` list and a `regions` map (`UiComponent` →
   `BorderRegion`); `regionOf` reads the map. The rare divergence — a child
   created with the border as its parent but never `add`ed — is accepted: such a
   child is laid out in the default centre region natively but has no Scala-side
   entry. A regionless `add(child)` places the child into centre (Swing's
   default-constraint behaviour), so the trait provides
   `override def add(child) = add(child, BorderRegion.Center)`.

Like the other containers the border fires no events of its own — laying
children out is a layout action, not a user gesture — and a programmatic write
(`spacing_=`) is silent; the event handling an example shows belongs to the
*children* (the buttons the border lays out), not to the container. `text` is
always the empty string and writing it does nothing.

### Scrollable content container: the scroll view does the work
A scroller is the sixth container and the first whose *content* scrolls when it
outgrows the visible area. AppKit's `NSScrollView` already does everything a
scroller needs — clipping, scrollers, scrolling — so the bridge does not
subclass it for behaviour, only to remember the user's enabled intent
(`OsuiScrollerView.userEnabled`): the scroll view is an `NSView`, not an
`NSControl`, so it has no native disabled state (the flow / border trick). The
content is adopted as the scroll view's *document view* (`setDocumentView:`),
the same arrangement the text area and list box already use internally.

Four decisions shape the module:

1. **A scroller holds at most one piece of content.** Adding a child to a
   scroller that already holds one replaces it: the old content is detached
   (`removeFromSuperview`) and left alive — this module never releases views —
   and the new one becomes the document view. Re-adding the content that is
   already held keeps a single copy, and removing a component that is not the
   content changes nothing (the native remove checks `documentView` first).
2. **The content keeps its own size, which is the size of the scrollable
   area.** `setDocumentView:` does not resize the document view, and its
   default autoresizing mask is not-sizable, so tiling never resizes it: the
   scroll view shows as much of the content as fits and provides scrollers for
   the rest. The spec asserts exactly this — content twice the visible height
   keeps its own size after being adopted.
3. **Both scrollers are on** (`hasVerticalScroller` / `hasHorizontalScroller`)
   with a bezel border, so content overflowing either axis scrolls; the bridge
   exposes no scroller-visibility knobs.
4. **No events.** Scrolling is a view action, not a user gesture the scroller
   reports, so — like the panel and the other layout containers — the scroller
   fires no events of its own and has no simulate helper; `text` is always the
   empty string. The event handling an example shows belongs to the *buttons
   around it* (one swaps the content, demonstrating the single-content
   contract).

### Collapsible / disclosure section: the first container that fires an event
AppKit has **no standalone expander control**, so the bridge builds a disclosure
section as its second **composite** (after the rating control): a plain `NSView`
carrying a header `NSButton` — a borderless button with a disclosure chevron
beside the title — on top, with the children adopted as the view's subviews. The
section is the seventh container and the **first container that fires an event**:
clicking the header flips the expanded state and reports it, because an expand /
collapse is a user gesture, not a layout action. Four decisions shape the module:

1. **The expanded state is a plain on/off that maps onto the check box's toggle
    dispatch.** Expanded is `CheckState.On`, collapsed `CheckState.Off`, so the
    section shares the `g_toggles` registration table, `osui_fire_toggle` and
    `ToggleCallback` with the check box, switch and radio — a section and a
    check box in one window keep their events separate by native handle. A
    freshly created section is **expanded** (the common case, and what makes the
    children visible from the start), and a programmatic `setExpanded` is
    silent — only a user-driven header click reports.
2. **The section view owns the state, so the click handler flips it.** Unlike
    the switch — whose control holds the state and whose action only reports it
    — the section view decides which children are hidden, so `fire:` flips
    `userExpanded`, re-applies the section, and *then* reports the move. The
    header's chevron (`chevron.down` / `chevron.right`, resolved via
    `imageWithSystemSymbolName:accessibilityDescription:` — verified with a
    standalone probe, whose first attempt used the wrong selector) and the
    children's visibility are repainted by one idempotent `osui_section_apply`
    that create, a programmatic write, a resize and the click all call.
3. **A child added while the section is collapsed starts hidden.** The view
    overrides `addSubview:` to hide any non-header subview adopted while
    collapsed, so a child created with the section as its parent — or moved into
    it by `nSectionAddChild` — never drifts out of step with the section's state.
    `enabled` is the user intent remembered on the view (the `NSView` is not an
    `NSControl`) *and* applied to the header, so a disabled section cannot be
    clicked; the header stays pinned to the top of the section across a resize.
4. **`text` is the section's title** (the one container whose label is
    meaningful), round-tripped through the header button's title.
    `Ui.simulateSectionToggle` sends the header's real action to its real
    target — the same method AppKit sends when the user clicks it — so
    registration and dispatch are genuinely exercised; the path is synchronous.

### Table / grid: the list box's foundation generalized to several columns
The table is the same `NSTableView` the list box uses, embedded in the same
bezel-bordered scroll view and served by the same target-as-data-source-and-
delegate shape — generalized from one column to many. Four things shape the
module:

1. **The cells render through the value-binding data source, as the list box
   does — verified with a standalone probe before writing a line of it.**
   Although `dataCell` is deprecated in the SDK, a column created with
   `initWithIdentifier:` still carries a default `NSTextFieldCell` (and an
   `NSTableHeaderCell` whose title renders in the header), so
   `objectValueForTableColumn:row:` — which is *not* deprecated — renders one
   cell per (row, column) with no view-based cell views at all. A
   programmatically created table already carries a header view (the probe
   checked), so the table simply keeps it where the list box removes it. The
   column AppKit asks about is mapped back to its index by pointer identity
   against the table's own column array; a ragged grid renders blanks for the
   cells a row does not hold, never a crash.
2. **Two JNI/AppKit traps, both caught by the suite on its first run.** The
   grid's outer Java array must have component type `String[]` — storing
   `String[]` rows into a `String[]` raises `ArrayStoreException`, so
   `nTableGetRows` builds it with `FindClass("[Ljava/lang/String;")`. And
   `[table tableColumns]` hands back the table's *own* array, so it must be
   copied before `removeTableColumn:` mutates it mid-enumeration (the SDK
   header's own recommendation — "make a copy of the array if you are going
   to manipulate the NSTableView"); enumerating the live array raises
   "collection was mutated while being enumerated" and kills the process. The
   first run survived only because a fresh table has zero columns; the second
   `setColumns` call is where it crashed.
3. **The pick shares the selection dispatch the combo box, list box and
   segmented control already use** (`g_selections` / `osui_fire_selection` /
   `SelectionCallback`), keyed by native handle — a table and a list box in
   one window keep their events separate. Programmatic writes stay silent
   through the `suppressEvent` flag and a re-pick of the already-selected row
   is not reported, exactly as for the list box. Replacing the grid with
   `setRows` clears the selection (a replaced grid starts with nothing
   selected); replacing only the headers with `setColumns` keeps it — the
   rows, and their indices, are untouched, so the selection is restored
   silently after the column rebuild.
4. **Column widths are a rendering detail, not part of the API.** Every
   column is sized when it is set to a generous estimate of its longest
   string — the header title or any cell — clamped to a readable range, and a
   grid wider than the frame scrolls horizontally (both scrollers are on).
   `text` is the selected row's cells joined with `" | "`, and writing it
   selects the first row whose joined cells match; `Ui.simulateTableSelect`
   drives the real selection path, so registration and dispatch are genuinely
   exercised.

### Tree view: the table's foundation given a hierarchy
The tree is an `NSOutlineView` in the same bezel-bordered scroll view and
served by the same target-as-data-source-and-delegate shape as the table —
generalized from a flat grid to a hierarchy. Four things shape the module:

1. **The data model is a flat list of nodes, each a label plus the flat index
   of its parent (`-1` for a root); the hierarchy is derived, not stored.**
   `numberOfChildrenOfItem:` counts the nodes whose parent is the item AppKit
   asks about, and `child:ofItem:` picks the index-th of them — so the native
   side stays two parallel arrays and the outline view's tree is computed on
   demand. Every node is represented by a stable `NSNumber` item created once
   per `setNodes` and keyed by its flat index, so the outline view can track
   each node's expand/collapse and selection state across reloads (a standalone
   probe confirmed the items round-trip). Cells render through the same
   value-binding data source the table uses — `objectValueForTableColumn:
   byItem:` — and the header view is removed (a tree is a single column of
   nodes with disclosure triangles, like the list box, not a titled grid).
2. **Expand / collapse is the outline view's own state, so the target stores
   none.** `isItemExpanded:` reads it and `expandItem:` / `collapseItem:` move
   it; a freshly replaced tree starts with every node collapsed (the fresh items
   have never been expanded) and nothing selected. The distinctive rule — a node
   nested inside a collapsed branch is not a visible row, so it cannot be picked
   until its branch is expanded — falls out for free: `rowForItem:` returns -1
   for a hidden node and the selection write is ignored.
3. **The reported index is the selected node's flat index, read back off the
   selected item, not its display row** — so the index is stable whether or not
   the node is nested inside a collapsed branch. The pick shares the selection
   dispatch the combo box, list box, table and segmented control already use
   (`g_selections` / `osui_fire_selection` / `SelectionCallback`), keyed by
   native handle; a re-pick of the already-selected node is not reported
   (AppKit does not post the notification when the selection is unchanged), and
   programmatic writes stay silent through the `suppressEvent` flag.
4. **The column width is a rendering detail, not part of the API**: the single
   column is sized at set time to the longest label, clamped to a readable
   range, and labels wider than the frame scroll horizontally. `text` is the
   selected node's label, and writing it selects the first node whose label
   matches; `Ui.simulateTreeSelect` drives the real selection path, so
   registration and dispatch are genuinely exercised.

### Outline / expandable list: the tree model rendered as columns
The browser is an `NSBrowser` in the same bezel-bordered scroll view and the
same target-as-delegate shape as the tree, but the hierarchy is shown as
COLUMNS instead of an indented tree: selecting a node reveals its children in
the next column (Finder's column view), so the "expand" of a branch is the pick
itself and there is no separate expand/collapse state. Four things shape the
module:

1. **The data model is the tree's: a flat list of nodes, each a label plus the
   flat index of its parent (`-1` for a root); the columns are derived, not
   stored.** The browser's item-based data source (the 10.6+ methods patterned
   after `NSOutlineView`'s) asks for the children of an item and the object
   value of a cell, so the same two parallel arrays drive it: column k holds
   the children of the node selected in column k-1, and the root level (item
   nil) holds the roots. Every node is a stable `NSNumber` item keyed by its
   flat index, and the columns are computed on demand.
2. **The "expand" of a branch is the pick itself, so a deep node is reachable
   directly.** A programmatic selection walks the ancestor chain from the node
   up to the root and selects each ancestor from the root down, which loads
   each column in turn and leaves the node selected in its own column. A
   standalone probe confirmed the chain selection settles at the deepest column
   with the right flat index, that a leaf opens no column, and — crucially —
   that a programmatic `selectRow:inColumn:` does NOT fire the control's
   action, so a programmatic write is silent by construction.
3. **The reported index is the deepest selected node's flat index, read back
   off the selected item** (`itemAtRow:inColumn:`), so it is stable whether or
   not the node is nested. The browser is an `NSControl` and AppKit posts no
   selection-changed notification, so the target doubles as the action target
   and reads the flat index off the selected item when the user picks; a re-pick
   of the already-selected node is not reported (the target remembers the last
   index it reported and stays silent when the index is unchanged).
4. **The pick shares the selection dispatch the combo box, list box, table and
   tree already use** (`g_selections` / `osui_fire_selection` /
   `SelectionCallback`), keyed by native handle. `text` is the selected node's
   label, and writing it selects the first node whose label matches, revealing
   its ancestors; `Ui.simulateBrowserSelect` drives the real selection path and
   reports through the same dedupe gate, so registration and dispatch are
   genuinely exercised.

### Image / icon view: bytes in, bytes out — and a click a plain image view never sends
The image view is an `NSImageView` that shows an image and reports a click.
Three things shape the module:

1. **The value is the image's bytes, stored verbatim for an exact round-trip.**
   Re-encoding a decoded `NSImage` is not byte-stable (a probe confirmed a PNG
   re-extracted from the view differs from the bytes it was set with), so the
   original encoded data is kept on the view as `NSData` and echoed back
   unchanged — `image` round-trips exactly, the same way the tree echoes back
   the labels it was given. An empty array clears the image.
2. **A plain `NSImageView` ignores the mouse, so the module subclasses it.**
   The subclass overrides `mouseUp:` to send the control's action via
   `sendAction:to:from:` (a probe confirmed the plain view fires nothing while
   the subclass fires), and its target calls the shared `osui_fire_click`.
3. **The click shares the dispatch the button and search field already use**
   (`osui_fire_click` / the `g_cbs` table / `ActionCallback`), keyed by native
   handle, so no new dispatch is introduced. `text` is always empty (an image
   has no title) and writing it is ignored; the view is attached directly (it
   scales its image rather than scrolling), so geometry and visibility apply to
   it itself; `Ui.simulateImageClick` drives the real click path.

### Custom drawing surface / canvas: an encoded command list, painted on demand
The canvas is a self-painting `NSControl` that renders a sequence of drawing
commands. Three things shape the module:

1. **The value is the commands' encoded form, stored verbatim for an exact
   round-trip.** The Scala codec (`CanvasCodec`) owns the wire format — a
   stream of fixed-size records (an opcode byte, then the shape's coordinates
   and colour as native-order IEEE-754 doubles, then a filled flag for
   rect/oval) — and the native layer keeps the encoded bytes unchanged and
   echoes them back, the same trick the image view uses, so `commands`
   round-trips exactly. The native `drawRect:` parses the same records to
   paint (stroke/fill via `NSBezierPath`); a malformed record stops painting,
   the same rule the Scala decoder follows.
2. **The shape algebra is minimal: a stroked line, and a rectangle or oval
   that is stroked or filled, each with an `Rgb` colour.** Coordinates are
   `Double`s in the canvas's own space (the toolkit's — AppKit's origin is the
   bottom-left); colour components are `Rgb`'s 0.0–1.0 doubles, and AppKit
   gives out-of-range components a defined (extended-sRGB) meaning, so no
   clamping is needed.
3. **A canvas carries no events of its own — it is a pure display surface,
   like a label.** `text` is always empty (a canvas has no title) and writing
   it is ignored; the base is `NSControl` so the enabled switch is the
   control's own. AppKit paints via its deferred display in a running app, but
   a probe confirmed it never runs without a run loop (`displayIfNeeded` /
   `display` / `updateWindows` all leave `drawRect:` uninvoked), so the test
   helper `Ui.forceCanvasRender` paints by calling `drawRect:` directly and
   reports the cumulative paint count.

### Rich text / web view: the HTML kept verbatim, and the event left out on purpose
The web view is a `WKWebView` that displays an HTML page. Three things shape
the module:

1. **The value is the page's HTML, stored verbatim for an exact round-trip.**
   `WKWebView` exposes no synchronous "current HTML" accessor (its `HTMLString`
   is an async JavaScript eval), so the original string is kept on the view
   (an immutable `NSString` copy) and echoed back unchanged — `html` round-trips
   exactly, the same trick the image view and canvas use. Writing the HTML also
   tells WebKit to load it (`loadHTMLString:baseURL:`, fire-and-forget): in a
   running app WebKit renders the page via its own deferred, run-loop-driven
   machinery, and under the test JVM (no run loop) the load is simply queued
   and never proceeds — safe, because the value round-trip does not depend on
   it.
2. **A web view carries no events of its own here — deliberately.** The
   page-load completion is an asynchronous, run-loop-driven notification (WebKit
   loads the page in a separate content process), which this bridge's
   synchronous, run-loop-free test model cannot exercise; betting the element
   on it would risk an untestable (or worse, flaky) path. So the web view is
   the display half of the page, like a label, and the load completion is left
   out on purpose rather than shipped untested.
3. **`WKWebView` is an `NSView`, not an `NSControl`, so it has no native
   disabled state of its own.** The enabled flag is therefore carried on the
   view subclass (`OsuiWebView`) and round-tripped for contract uniformity — it
   has no rendering or interaction effect. `text` is always empty (a web view
   has no title) and writing it is ignored; the view is attached directly (it IS
   the page surface, not a scrolling widget), so geometry and visibility apply
   to it itself. A probe confirmed the class is registered and the whole
   create/load/round-trip path works under the test JVM before any of this was
   committed.

### Tab strip: a direct selection integer, and the delegate fires for programmatic picks too
The tab strip is an `NSTabView` that shows exactly one tab at a time. Four
things shape the module:

1. **The selected index is a direct integer.** `NSTabView` exposes
   `selectTabViewItemAtIndex:` / `selectedTabViewItem`, so the selected index is
   read and written synchronously — the same clean shape as the combo box and
   list box. Tabs are `NSTabViewItem`s carrying a label; `tabs` round-trips them.
2. **The delegate fires for a user pick AND a programmatic selection alike.**
   AppKit drives `tabView:didSelectTabViewItem:` for every selection, so the
   delegate stays silent while the bridge makes a programmatic change (the
   `suppressEvent` flag) — the same contract the list box follows. A re-pick of
   the already-selected tab does NOT re-fire the delegate (probe-verified),
   matching the list box's dedupe behaviour.
3. **`selectTabViewItemAtIndex:` RAISES `NSRangeException` for an out-of-range
   index** (probe-verified), so every entry point guards the index before calling
   it, exactly as the list box does. A tab strip always shows one tab, so it
   cannot be deselected, and replacing the tab list selects the first tab (an
   empty list selects nothing).
4. **`NSTabView` is an `NSView`, not an `NSControl`, so it has no native disabled
   state of its own.** The enabled flag is therefore remembered on the target
   (`OsuiTabStripTarget`) and round-tripped, the same trick the panel, stack and
   web view use for their switches.

Probes confirmed the class is registered, the delegate behaviour above, and the
empty-tab-view case (`selectedTabViewItem` is nil) before any of this was
committed. The split pane — §1's other probe candidate — was probed too:
`NSSplitView` is registered and its divider position can be set, but it has no
direct position getter (it must be derived from the first subview's frame) and it
is a container of panes, a larger scope, so the tab strip was the cleaner
candidate to implement first.

### Timer: a headless periodic callback that fires with no run loop
The timer is the first **headless** element: no view, no geometry, no parent — a
periodic callback, not a widget. AppKit's own timer (`NSTimer`) only fires from
a run loop, and this bridge's test JVM has none, so the bridge uses a GCD
dispatch-source timer instead: it is driven by GCD's own threads and fires with
no run loop anywhere (probe-verified — a 50 ms period ticks ~7 times in 360 ms
with no run loop). Five behaviours (all probe-verified) shape the module:

1. **A freshly created source starts SUSPENDED** (zero ticks before
   `dispatch_resume`), so creation leaves it suspended and `start` is what makes
   it tick.
2. **start/stop ride on suspend/resume**, and the suspend count is a counter, so
   the two stay paired: `start` on a running timer and `stop` on a stopped one
   are no-ops, and an unbalanced resume would leave the timer stuck suspended.
3. **Resuming past a long stop fires an immediate tick** (the deadline is
   absolute and has passed), so `start` re-arms the deadline first — re-arming a
   suspended source works and defers the first tick — and the first tick always
   lands a full interval after `start`.
4. **The tick fires on the timer's own serial GCD queue, not the AppKit main
   thread**: a periodic callback is time-driven, and the GCD queue is the one
   queue guaranteed to be serviced with no run loop. This makes the tick the
   first event that reaches Scala off the UI thread; the fire dispatcher's
   JVM attach/detach carries it from that thread — the same path the main-queue
   threads already take in the test JVM (whose main queue is serviced by the
   idle process main thread). A listener that touches UI must hop to the UI
   thread itself, so the example's tick listener only prints and its status line
   is reconciled by the start/stop buttons (which run on the UI thread).
5. **The process exits cleanly even with timers still running** (probe-verified),
   so the forked test JVM exits even if a test leaves a timer behind; the specs
   still stop every timer they start, because a running timer keeps ticking for
   the lifetime of the process unless stopped (resource disposal is §6's task).

The interval is fixed at creation and carried on the Scala instance (like the
rating control's `maxRating`); a non-positive interval clamps to 1 ms, natively
and in Scala, so the carried interval matches what the native layer ticks at.
The tick routes through its own `g_ticks` table, `osui_fire_tick` and
`TickCallback.onTick()V` / `TickEvent` family — a tick is neither a click nor a
value change, so it borrows no dispatch. `offTick` detaches the native callback
when the last listener is removed but does NOT stop the timer (a running timer
keeps ticking, it just notifies nobody); a fresh registration reinstalls the
callback.

### Accessibility: the first cross-cutting hook — on the root trait, one generic native pair
The accessibility label / role hook is the first hook that lives on the root
`UiComponent` trait rather than on a per-widget trait: every component carries
it (36 classes implement it directly; GroupBox inherits it from Panel). That is
because accessibility is universal — every AppKit UI element has an
accessibility label and role — so it belongs on the root alongside text /
enabled / visible / bounds, not on any one widget. It is also the first hook
whose native handle is *any* widget's object.

The native side is therefore **one generic pair of functions**
(`osui_accessibility.m`), not one pair per widget: the handle is any widget's
native object (an `NSView`, an `NSControl` or an `NSWindow`), and the four
accessibility selectors are declared in a small local protocol
(`OsuiAccessibility <NSObject>`) and sent type-safely, each guarded by
`respondsToSelector:`. A handle that does not carry a selector is a safe no-op
(set) / neutral value (get). Every *other* hook is per-widget natively because
its events / values are widget-specific; a label / role is a plain `NSView`
property, so one pair serves every widget. The selectors are declared locally
rather than imported from AppKit's accessibility protocol (whose exact shape
varies across SDKs), and the protocol inherits `NSObject` so the guard's
`respondsToSelector:` is in scope.

Probe-verified defaults (probes 18–19), all pinned by `AccessibilitySpec`:
1. **A freshly created widget reports the role `"AXUnknown"`** — AppKit's
   neutral role — on every widget kind probed (`NSView`, `NSButton`,
   `NSTextField`, `NSSlider`, `NSPopUpButton`).
2. **A freshly created widget reports the empty label — except a button.** A
   button's accessibility label is *derived from its title* by AppKit (an
   `NSButton` titled "T" reports the label "T"), so a fresh bridge button's
   label is its title, not the empty string. The spec pins the empty default on
   a slider (which carries no derived label) and pins the button's round-trip
   over the derivation.
3. **A write is a plain set:** it fires no event (accessibility carries no
   events of its own) and leaves the widget's own text untouched — the spec pins
   both.

The role rides as the **plain string** AppKit reports (`"AXButton"`,
`"AXStaticText"`, …) rather than a lossy Scala enum, so it round-trips exactly
on every platform; the label is likewise a plain string (empty = "no label
set"). Both are declared on `UiComponent` as `accessibilityLabel` /
`accessibilityRole` (get + `accessibilityLabel_=` / `accessibilityRole_=`), and
the generic JNI entry points are `nAccessibilityGetLabel` /
`nAccessibilitySetLabel` / `nAccessibilityGetRole` / `nAccessibilitySetRole`.
