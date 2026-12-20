package osui.macos

/**
 * Low-level JNI facade. Every method here is a thin `@native` binding to a
 * C function in the macOS native module. This is the ONLY place that contains
 * `native` declarations — traits cannot declare them in Scala 3, so all JNI
 * entry points live in concrete classes.
 *
 * This class is implementation detail of the macOS module: user-facing code
 * talks to the OS-neutral `osui.ui` package instead.
 *
 * The `handle` values are 64-bit native pointers returned by the OS as opaque
 * longs; Scala never dereferences them.
 */
class JniBridge:
  NativeLoader.ensureLoaded()

  // ---- application lifecycle ----
  /** Create the shared NSApplication. Must be called before any UI work. */
  @native def nAppStart(): Long
  /** Block the current (main) thread running the AppKit event loop. */
  @native def nRunLoop(): Unit
  /** Stop the AppKit event loop (causes nRunLoop to return). */
  @native def nAppStop(): Unit
  /**
    * Set the application icon from the encoded image bytes (e.g. PNG). An empty
    * array clears the icon. AppKit keeps the image in the dock tile, the window
    * icon and the menu bar.
    */
  @native def nAppSetIcon(bytes: Array[Byte]): Unit

  // ---- disposal ----
  /**
   * Release the native resources behind a component's handle: every callback
   * registration for the handle is removed (so no event can fire again), then
   * the native object itself is released on the main queue. A zero handle is a
   * no-op, which is what makes a disposed component inert: the Scala side
   * zeroes the handle after this returns.
   */
  @native def nDispose(handle: Long): Unit

  // ---- window ----
  @native def nWindowCreate(title: String, x: Int, y: Int, w: Int, h: Int): Long
  @native def nWindowOpen(handle: Long): Unit
  @native def nWindowClose(handle: Long): Unit
  @native def nWindowSetTitle(handle: Long, title: String): Unit
  @native def nWindowTitle(handle: Long): String
  @native def nWindowShow(handle: Long): Unit

  /**
   * Register a callback invoked when the user closes the window (close button
   * or ⌘W). Passing `null` removes a previous registration.
   */
  @native def nWindowSetCloseCallback(handle: Long, callback: WindowCloseCallback): Unit

  /**
   * Register a callback invoked when an IDE surface drag is dropped on the window.
   * The window's content view is the drop target: it registers for the custom
   * surface-drag type and reports the dropped payload's text. Passing `null`
   * removes a previous registration.
   */
  @native def nWindowSetDropCallback(handle: Long, callback: WindowDropCallback): Unit

  /** Register a callback invoked when a drag session carrying an IDE surface
    * ends outside any IDE window. Passing `null` removes it. */
  @native def nSurfaceDragEndSetCallback(handle: Long, callback: SurfaceDragEndCallback): Unit

  /**
   * Drop `data` onto the window as if the user dropped an IDE surface on it,
   * routing the drop through the same callback the real drop reaches. For
   * tests.
   */
  @native def nSimulateWindowDrop(handle: Long, data: String, x: Int, y: Int): Unit

  /** Writes {x, y, width, height} into the supplied array. */
  @native def nWindowGetBounds(handle: Long, out: Array[Int]): Unit
  /** Move and resize the window in one step. */
  @native def nWindowSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit

  /** Hide the window without destroying it, so it can be shown again. */
  @native def nWindowHide(handle: Long): Unit
  /** Whether the window is currently on screen. */
  @native def nWindowIsVisible(handle: Long): Boolean

  /** Minimise the window into the Dock. */
  @native def nWindowMinimize(handle: Long): Unit
  /** Restore a minimised window. */
  @native def nWindowDeminiaturize(handle: Long): Unit
  /** Whether the window is currently minimised. */
  @native def nWindowIsMinimized(handle: Long): Boolean

  /** Toggle maximised (zoomed) state. */
  @native def nWindowMaximize(handle: Long): Unit
  /** Whether the window is currently maximised. */
  @native def nWindowIsMaximized(handle: Long): Boolean

  /** Bring the window above every other window. */
  @native def nWindowRaise(handle: Long): Unit
  /** Send the window below every other window. */
  @native def nWindowLower(handle: Long): Unit

  /** Activate the application and make this window key. */
  @native def nWindowActivate(handle: Long): Unit
  /** Whether this window is the application's key window. */
  @native def nWindowIsActive(handle: Long): Boolean
  /** Whether the window may take keyboard focus at all. */
  @native def nWindowSetFocusable(handle: Long, focusable: Boolean): Unit
  /** Whether the window may take keyboard focus at all. */
  @native def nWindowIsFocusable(handle: Long): Boolean
  /**
   * Make the view with the given native handle the window's first responder.
   * `0L` releases first responder.
   */
  @native def nWindowSetFirstResponder(handle: Long, view: Long): Unit

  // ---- window appearance ----
  // The window's visual appearance, as an osui.common.Appearance jniValue:
  // 0=system, 1=light, 2=dark. Setting one forces it on the window; 0 makes
  // the window follow the OS again. Getting one reports the forced appearance,
  // or the OS appearance the window resolves to when it follows the system.
  @native def nWindowSetAppearance(handle: Long, appearance: Int): Unit
  @native def nWindowGetAppearance(handle: Long): Int

  // ---- button ----
  @native def nButtonCreate(parent: Long, title: String, x: Int, y: Int, w: Int, h: Int): Long
  @native def nButtonSetTitle(handle: Long, title: String): Unit
  @native def nButtonGetTitle(handle: Long): String
  @native def nButtonSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nButtonIsEnabled(handle: Long): Boolean
  @native def nButtonSetVisible(handle: Long, visible: Boolean): Unit
  @native def nButtonIsVisible(handle: Long): Boolean
  @native def nButtonSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nButtonGetBounds(handle: Long, out: Array[Int]): Unit

  // ---- check box ----
  // `state` is an osui.common.CheckState jniValue: 0=off, 1=on, 2=mixed.
  @native def nCheckBoxCreate(
      parent: Long,
      title: String,
      x: Int,
      y: Int,
      w: Int,
      h: Int
  ): Long
  @native def nCheckBoxSetTitle(handle: Long, title: String): Unit
  @native def nCheckBoxGetTitle(handle: Long): String
  @native def nCheckBoxSetState(handle: Long, state: Int): Unit
  @native def nCheckBoxGetState(handle: Long): Int
  /** Whether this control's toolkit supports the mixed (tri-state) value. */
  @native def nCheckBoxSupportsMixedState(handle: Long): Boolean
  @native def nCheckBoxSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nCheckBoxIsEnabled(handle: Long): Boolean
  @native def nCheckBoxSetVisible(handle: Long, visible: Boolean): Unit
  @native def nCheckBoxIsVisible(handle: Long): Boolean
  @native def nCheckBoxSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nCheckBoxGetBounds(handle: Long, out: Array[Int]): Unit

  // ---- label (static text) ----
  // `alignment` is an osui.common.Alignment jniValue: 0=start, 1=center, 2=end.
  @native def nLabelCreate(
      parent: Long,
      text: String,
      x: Int,
      y: Int,
      w: Int,
      h: Int,
      alignment: Int
  ): Long
  @native def nLabelSetText(handle: Long, text: String): Unit
  @native def nLabelGetText(handle: Long): String
  @native def nLabelSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nLabelIsEnabled(handle: Long): Boolean
  @native def nLabelSetVisible(handle: Long, visible: Boolean): Unit
  @native def nLabelIsVisible(handle: Long): Boolean
  @native def nLabelSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nLabelGetBounds(handle: Long, out: Array[Int]): Unit
  @native def nLabelSetAlignment(handle: Long, alignment: Int): Unit
  @native def nLabelGetAlignment(handle: Long): Int
  /** `maxLines` of 1 is a single line, 0 means unlimited. */
  @native def nLabelSetMaxLines(handle: Long, maxLines: Int): Unit
  @native def nLabelGetMaxLines(handle: Long): Int

  // ---- text field (single-line editable input) ----
  @native def nTextFieldCreate(
      parent: Long,
      text: String,
      x: Int,
      y: Int,
      w: Int,
      h: Int
  ): Long
  @native def nTextFieldSetText(handle: Long, text: String): Unit
  @native def nTextFieldGetText(handle: Long): String
  @native def nTextFieldSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nTextFieldIsEnabled(handle: Long): Boolean
  @native def nTextFieldSetVisible(handle: Long, visible: Boolean): Unit
  @native def nTextFieldIsVisible(handle: Long): Boolean
  @native def nTextFieldSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nTextFieldGetBounds(handle: Long, out: Array[Int]): Unit
  /** Greyed-out hint shown while the field is empty. */
  @native def nTextFieldSetPlaceholder(handle: Long, placeholder: String): Unit
  @native def nTextFieldGetPlaceholder(handle: Long): String
  /** Whether the text may be edited (false for a read-only display field). */
  @native def nTextFieldSetEditable(handle: Long, editable: Boolean): Unit
  @native def nTextFieldIsEditable(handle: Long): Boolean

  // ---- password field (single-line secret input) ----
  // An NSSecureTextField: the same surface as the text field above, but every
  // character is rendered as a bullet. The handle is the field itself; its
  // text is still reported unmasked (masking is a rendering concern).
  @native def nPasswordFieldCreate(
      parent: Long,
      text: String,
      x: Int,
      y: Int,
      w: Int,
      h: Int
  ): Long
  @native def nPasswordFieldSetText(handle: Long, text: String): Unit
  @native def nPasswordFieldGetText(handle: Long): String
  @native def nPasswordFieldSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nPasswordFieldIsEnabled(handle: Long): Boolean
  @native def nPasswordFieldSetVisible(handle: Long, visible: Boolean): Unit
  @native def nPasswordFieldIsVisible(handle: Long): Boolean
  @native def nPasswordFieldSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nPasswordFieldGetBounds(handle: Long, out: Array[Int]): Unit
  /** Greyed-out hint shown while the field is empty. */
  @native def nPasswordFieldSetPlaceholder(handle: Long, placeholder: String): Unit
  @native def nPasswordFieldGetPlaceholder(handle: Long): String
  /** Whether the text may be edited (false for a read-only display field). */
  @native def nPasswordFieldSetEditable(handle: Long, editable: Boolean): Unit
  @native def nPasswordFieldIsEditable(handle: Long): Boolean

  // ---- text area (multi-line editable input) ----
  // The handle is the NSTextView; the enclosing NSScrollView (the widget the
  // user actually sees) is tracked natively alongside it.
  @native def nTextAreaCreate(
      parent: Long,
      text: String,
      x: Int,
      y: Int,
      w: Int,
      h: Int
  ): Long
  @native def nTextAreaSetText(handle: Long, text: String): Unit
  @native def nTextAreaGetText(handle: Long): String
  @native def nTextAreaSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nTextAreaIsEnabled(handle: Long): Boolean
  @native def nTextAreaSetVisible(handle: Long, visible: Boolean): Unit
  @native def nTextAreaIsVisible(handle: Long): Boolean
  @native def nTextAreaSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nTextAreaGetBounds(handle: Long, out: Array[Int]): Unit
  /** Whether the text may be edited (false for a read-only display area). */
  @native def nTextAreaSetEditable(handle: Long, editable: Boolean): Unit
  @native def nTextAreaIsEditable(handle: Long): Boolean

  // ---- text area editing & highlighting ----
  // The selection, the caret and per-range display attributes: the surface an
  // editor built on the area (autocomplete, syntax highlighting) needs. The
  // selection rides as a half-open {start, end} pair; highlighting applies
  // sRGB colours and font traits to a character range without touching the
  // text itself.
  /** Writes {start, end} of the current selection into the supplied array. */
  @native def nTextAreaGetSelection(handle: Long, out: Array[Int]): Unit
  /** Moves the selection to `[start, end)`, clamped to the document. */
  @native def nTextAreaSetSelection(handle: Long, start: Int, end: Int): Unit
  /** Inserts `text` at the caret, replacing the selection; fires the change. */
  @native def nTextAreaInsertText(handle: Long, text: String): Unit
  /** Writes the caret's screen rectangle {x, y, w, h} into the array. */
  @native def nTextAreaGetCaretRect(handle: Long, out: Array[Int]): Unit
  /**
   * Apply display attributes to `[from, from + length)`: `fg` (4 sRGB
   * components) is always applied; `bg` is applied only when it holds 4
   * components with a positive alpha; `bold` / `italic` derive the matching
   * font traits from the area's font.
   */
  @native def nTextAreaHighlightRange(
      handle: Long,
      from: Int,
      length: Int,
      fg: Array[Double],
      bg: Array[Double],
      bold: Boolean,
      italic: Boolean
  ): Unit

  /**
   * Drop the display attributes (highlighting) from `[from, from + length)`,
   * restoring the area's default drawing. Clamped to the document.
   */
  @native def nTextAreaClearHighlighting(
      handle: Long,
      from: Int,
      length: Int
  ): Unit

  // ---- text area surface palette ----
  // The area's own drawing colours: the document background and the default
  // text colour. Each is 4 sRGB components (red, green, blue, alpha) and
  // round-trips exactly. Setting the foreground re-colours the whole document
  // and the text typed from now on; clearing a highlight restores the
  // palette's foreground rather than the toolkit's fixed default.
  @native def nTextAreaSetBackground(
      handle: Long,
      red: Double,
      green: Double,
      blue: Double,
      alpha: Double
  ): Unit
  /** Writes {red, green, blue, alpha} into the supplied array. */
  @native def nTextAreaGetBackground(handle: Long, out: Array[Double]): Unit
  @native def nTextAreaSetForeground(
      handle: Long,
      red: Double,
      green: Double,
      blue: Double,
      alpha: Double
  ): Unit
  /** Writes {red, green, blue, alpha} into the supplied array. */
  @native def nTextAreaGetForeground(handle: Long, out: Array[Double]): Unit

  /**
   * Associate a key callback with a text area's native handle. Shares the
   * keyboard's registration table and `KeyCallback` contract: an area reports
   * the same `KeyEvent`, so both route through the same dispatch. Passing
   * `null` removes a previous registration.
   */
  @native def nTextAreaSetKeyCallback(handle: Long, callback: KeyCallback): Unit

  /**
   * Press `key` (keyCode `keyCode`, modifiers `modifiers`) on a text area as
   * if the user pressed it, routing the event through the same callback the
   * real key press reaches. For tests.
   */
  @native def nSimulateTextAreaKeyDown(
      handle: Long,
      key: String,
      keyCode: Int,
      modifiers: Int
  ): Unit

  /**
   * Release `key` (keyCode `keyCode`, modifiers `modifiers`) on a text area as
   * if the user released it, routing the event through the same callback the
   * real key release reaches. For tests.
   */
  @native def nSimulateTextAreaKeyUp(
      handle: Long,
      key: String,
      keyCode: Int,
      modifiers: Int
  ): Unit

  // ---- event wiring ----
  /**
   * Associate a Scala callback object with a native handle so events route
   * back. Passing `null` removes a previous registration.
   *
   * The native side echoes the *same handle* back into `onClick`, so the
   * handle is the routing key used to find the Scala widget.
   */
  @native def nSetActionCallback(handle: Long, callback: ActionCallback): Unit

  /** Fire a click on the main queue as if the user clicked (for tests). */
  @native def nSimulateClick(handle: Long): Unit

  /**
   * Associate a text-change callback with a native handle. Passing `null`
   * removes a previous registration.
   */
  @native def nTextFieldSetTextChangeCallback(handle: Long, callback: TextChangeCallback): Unit

  /**
   * Associate a text-change callback with a password field's native handle.
   * Shares the text field's registration table and `TextChangeCallback`
   * contract: a secure field reports the same `ValueChangeEvent`, so both
   * route through the same dispatch. Passing `null` removes a previous
   * registration.
   */
  @native def nPasswordFieldSetTextChangeCallback(handle: Long, callback: TextChangeCallback): Unit

  /**
   * Replace a text field's contents and report it as a user edit, with the
   * same old/new values the real typing path produces. For tests.
   */
  @native def nSimulateTextFieldEdit(handle: Long, text: String): Unit

  /**
   * Replace a password field's contents and report it as a user edit, with
   * the same old/new values the real typing path produces. For tests.
   */
  @native def nSimulatePasswordFieldEdit(handle: Long, text: String): Unit

  /**
   * Associate a text-change callback with a text area's native handle. This
   * shares the text field's callback contract: an area reports the same
   * `ValueChangeEvent`, so both route through the same dispatch. Passing
   * `null` removes a previous registration.
   */
  @native def nTextAreaSetTextChangeCallback(handle: Long, callback: TextChangeCallback): Unit

  /**
   * Replace a text area's contents and report it as a user edit, with the
   * same old/new values the real typing path produces. For tests.
   */
  @native def nSimulateTextAreaEdit(handle: Long, text: String): Unit

  /**
   * Insert text into a text area through AppKit's real editing entry point
   * (`insertText:`), so the `NSTextViewDelegate` hook — and the old/new value
   * handling around it — is genuinely exercised rather than bypassed. For
   * tests. (The use-after-free this was added around is not reliably
   * reproducible from a test; this guards the real path's behaviour.)
   */
  @native def nSimulateTextAreaType(handle: Long, text: String): Unit

  /**
   * Associate a toggle callback with a native handle. Passing `null` removes a
   * previous registration.
   */
  @native def nCheckBoxSetStateChangedCallback(handle: Long, callback: ToggleCallback): Unit

  /**
   * Toggle a check box as if the user clicked it, routing the change through
   * the same callback path. For tests.
   */
  @native def nSimulateToggle(handle: Long): Unit

  // ---- radio button group ----
  // The group owns the AppKit action selector that keys its members' mutual
  // exclusivity; buttons sharing the group's selector and superview form one
  // native group. See the native module for the grouping mechanism.
  @native def nRadioGroupCreate(parent: Long): Long

  // ---- radio button ----
  // Selection is On/Off only — a radio has no mixed state.
  @native def nRadioButtonCreate(
      group: Long,
      title: String,
      x: Int,
      y: Int,
      w: Int,
      h: Int
  ): Long
  @native def nRadioButtonSetTitle(handle: Long, title: String): Unit
  @native def nRadioButtonGetTitle(handle: Long): String
  @native def nRadioButtonSetSelected(handle: Long, selected: Boolean): Unit
  @native def nRadioButtonIsSelected(handle: Long): Boolean
  @native def nRadioButtonSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nRadioButtonIsEnabled(handle: Long): Boolean
  @native def nRadioButtonSetVisible(handle: Long, visible: Boolean): Unit
  @native def nRadioButtonIsVisible(handle: Long): Boolean
  @native def nRadioButtonSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nRadioButtonGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a toggle callback with a radio button's native handle. Shares
   * the check box's registration table and `ToggleCallback` contract: a radio
   * reports the same `ToggleEvent`, so both route through the same dispatch.
   * Passing `null` removes a previous registration.
   */
  @native def nRadioButtonSetStateChangedCallback(handle: Long, callback: ToggleCallback): Unit

  /**
   * Click a radio button through AppKit's real click path (`performClick:`),
   * so the group's exclusivity and the callback dispatch are genuinely
   * exercised rather than bypassed. For tests.
   */
  @native def nSimulateRadioClick(handle: Long): Unit

  // ---- combo box (drop-down list) ----
  // An NSComboBox. The selected index is tracked natively (AppKit exposes no
  // `selectedIndex` accessor); the native delegate fires the selection event
  // when the user picks an item. `text` is the field's current value.
  @native def nComboBoxCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nComboBoxSetItems(handle: Long, items: Array[String]): Unit
  @native def nComboBoxGetItems(handle: Long): Array[String]
  @native def nComboBoxSetSelectedIndex(handle: Long, index: Int): Unit
  @native def nComboBoxGetSelectedIndex(handle: Long): Int
  /** Whether the user may type an arbitrary value (vs. picking from the list). */
  @native def nComboBoxSetEditable(handle: Long, editable: Boolean): Unit
  @native def nComboBoxIsEditable(handle: Long): Boolean
  /** The field's current value (the selected item, or typed text). */
  @native def nComboBoxSetText(handle: Long, text: String): Unit
  @native def nComboBoxGetText(handle: Long): String
  @native def nComboBoxSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nComboBoxIsEnabled(handle: Long): Boolean
  @native def nComboBoxSetVisible(handle: Long, visible: Boolean): Unit
  @native def nComboBoxIsVisible(handle: Long): Boolean
  @native def nComboBoxSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nComboBoxGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a selection-change callback with a combo box's native handle.
   * Passing `null` removes a previous registration.
   */
  @native def nComboBoxSetSelectionChangedCallback(handle: Long, callback: SelectionCallback): Unit

  /**
   * Select an item in a combo box as if the user picked it from the drop-down,
   * routing the change through the same callback the real selection reaches.
   * For tests.
   */
  @native def nSimulateComboBoxSelect(handle: Long, index: Int): Unit

  // ---- list box (single-column NSTableView) ----
  // A list box shows the whole list and reports the picked row. The handle is
  // the NSTableView; geometry/visibility live on the enclosing scroll view.
  // `text` has no native counterpart: the Scala class derives it from the
  // selection.
  @native def nListBoxCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /** Replaces the whole list and clears the selection. */
  @native def nListBoxSetItems(handle: Long, items: Array[String]): Unit
  @native def nListBoxGetItems(handle: Long): Array[String]
  /** An out-of-range index is ignored; a list box cannot be deselected. */
  @native def nListBoxSetSelectedIndex(handle: Long, index: Int): Unit
  @native def nListBoxGetSelectedIndex(handle: Long): Int
  @native def nListBoxSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nListBoxIsEnabled(handle: Long): Boolean
  @native def nListBoxSetVisible(handle: Long, visible: Boolean): Unit
  @native def nListBoxIsVisible(handle: Long): Boolean
  @native def nListBoxSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nListBoxGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a selection-change callback with a list box's native handle.
   * Shares the combo box's SelectionCallback contract. Passing `null` removes
   * a previous registration.
   */
  @native def nListBoxSetSelectionChangedCallback(handle: Long, callback: SelectionCallback): Unit

  /**
   * Select an item in a list box as if the user picked it from the list,
   * routing the change through the same callback the real selection reaches.
   * For tests.
   */
  @native def nSimulateListBoxSelect(handle: Long, index: Int): Unit

  // ---- tab strip (NSTabView) ----
  // A tab strip shows one tab at a time and reports the picked tab. The handle
  // is the NSTabView; it is attached directly (it IS the strip), so
  // geometry/visibility apply to it itself. An NSTabView is an NSView, not an
  // NSControl, so it has no native disabled state — the enabled flag is
  // remembered on the native target and round-tripped. `text` has no native
  // counterpart: the Scala class derives it from the selection.
  @native def nTabStripCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nTabStripSetClosable(handle: Long, closable: Boolean): Unit
  /** VerticalAlignment jniValue: 0=top, 1=center, 2=bottom. */
  @native def nTabStripSetVerticalAlignment(handle: Long, alignment: Int): Unit
  @native def nTabStripGetVerticalAlignment(handle: Long): Int
  @native def nTabStripSetPalette(
      handle: Long,
      background: Array[Double],
      foreground: Array[Double]
  ): Unit
  @native def nTabStripGetPalette(handle: Long, out: Array[Double]): Unit
  /** Rebuilds the strip and selects the first tab (an empty list selects
    * nothing — a tab strip always shows exactly one tab). */
  @native def nTabStripSetTabs(handle: Long, tabs: Array[String]): Unit
  @native def nTabStripSetDragPayloads(handle: Long, payloads: Array[String]): Unit
  @native def nTabStripGetTabs(handle: Long): Array[String]
  /** An out-of-range index is ignored; a tab strip cannot be deselected. */
  @native def nTabStripSetSelectedIndex(handle: Long, index: Int): Unit
  /** Returns the selected tab's index, or -1 when there are no tabs. */
  @native def nTabStripGetSelectedIndex(handle: Long): Int
  @native def nTabStripSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nTabStripIsEnabled(handle: Long): Boolean
  @native def nTabStripSetVisible(handle: Long, visible: Boolean): Unit
  @native def nTabStripIsVisible(handle: Long): Boolean
  @native def nTabStripSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nTabStripGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a selection-change callback with a tab strip's native handle.
   * Shares the combo box / list box SelectionCallback contract. Passing `null`
   * removes a previous registration.
   */
  @native def nTabStripSetSelectionChangedCallback(handle: Long, callback: SelectionCallback): Unit

  /**
   * Select a tab in a tab strip as if the user picked it from the strip,
   * routing the change through the same callback the real selection reaches.
   * For tests.
   */
  @native def nSimulateTabStripSelect(handle: Long, index: Int): Unit
  /** Whether a local point is routed to the tab view by the window hit-test. */
  @native def nTabStripHitTestIsSelf(handle: Long, x: Int, y: Int): Boolean
  /** Simulate a mouse-down on an item at a local y coordinate; for tests. */
  @native def nSimulateTabStripMouseDown(handle: Long, index: Int, y: Int): Unit
  /** Simulate clicking a tab's close icon. For tests. */
  @native def nSimulateTabStripClose(handle: Long, index: Int): Unit

  // ---- table / grid (multi-column NSTableView) ----
  // The table is the list box's foundation generalized to several columns:
  // the handle is the NSTableView; geometry/visibility live on the enclosing
  // scroll view. The table starts with no columns — `nTableSetColumns` and
  // `nTableSetRows` replace the headers and the grid right after creation,
  // which is also how a later change arrives.
  @native def nTableCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /** Replaces the header titles; the selection stays (the rows are untouched). */
  @native def nTableSetColumns(handle: Long, columns: Array[String]): Unit
  @native def nTableGetColumns(handle: Long): Array[String]
  /** One `Array[String]` of cell values per row (rows may be ragged);
    * replaces the whole grid and clears the selection. */
  @native def nTableSetRows(handle: Long, rows: Array[Array[String]]): Unit
  @native def nTableGetRows(handle: Long): Array[Array[String]]
  /** An out-of-range index is ignored; a table cannot be deselected. */
  @native def nTableSetSelectedIndex(handle: Long, index: Int): Unit
  @native def nTableGetSelectedIndex(handle: Long): Int
  @native def nTableSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nTableIsEnabled(handle: Long): Boolean
  @native def nTableSetVisible(handle: Long, visible: Boolean): Unit
  @native def nTableIsVisible(handle: Long): Boolean
  @native def nTableSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nTableGetBounds(handle: Long, out: Array[Int]): Unit

  /**
    * Associate a selection-change callback with a table's native handle.
    * Shares the combo box's SelectionCallback contract. Passing `null` removes
    * a previous registration.
    */
  @native def nTableSetSelectionChangedCallback(handle: Long, callback: SelectionCallback): Unit

  /**
    * Select a row in a table as if the user picked it from the grid, routing
    * the change through the same callback the real selection reaches. For
    * tests.
    */
  @native def nSimulateTableSelect(handle: Long, index: Int): Unit

  // ---- tree view (hierarchical NSOutlineView) ----
  // The tree is the table's foundation given a hierarchy: the handle is the
  // NSOutlineView; geometry/visibility live on the enclosing scroll view. The
  // tree is a flat list of nodes — each with a label and the flat index of its
  // parent (-1 for a root) — rendered as a hierarchy with disclosure triangles.
  // `nTreeSetNodes` replaces the whole tree (collapsing every node and clearing
  // the selection), which is also how the initial data arrives right after
  // creation.
  @native def nTreeCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /** VerticalAlignment jniValue: 0=top, 1=center, 2=bottom. */
  @native def nTreeSetVerticalAlignment(handle: Long, alignment: Int): Unit
  @native def nTreeGetVerticalAlignment(handle: Long): Int
  /** Parallel `labels` / `parents` / `icons` arrays; replaces the whole tree
    * and clears the selection. `icons` is parallel to `labels` (the system
    * symbol name, or "" for none). */
  @native def nTreeSetNodes(
      handle: Long,
      labels: Array[String],
      parents: Array[Int],
      icons: Array[String]
  ): Unit
  @native def nTreeGetLabels(handle: Long): Array[String]
  @native def nTreeGetParents(handle: Long): Array[Int]
  @native def nTreeGetIcons(handle: Long): Array[String]
  /** Whether the node at `index` is expanded (its children are visible). */
  @native def nTreeIsExpanded(handle: Long, index: Int): Boolean
  /** Expand / collapse the node at `index`; an out-of-range index is ignored. */
  @native def nTreeSetExpanded(handle: Long, index: Int, expanded: Boolean): Unit
  /** An out-of-range or hidden index is ignored; a tree cannot be deselected. */
  @native def nTreeSetSelectedIndex(handle: Long, index: Int): Unit
  @native def nTreeGetSelectedIndex(handle: Long): Int
  @native def nTreeSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nTreeIsEnabled(handle: Long): Boolean
  @native def nTreeSetVisible(handle: Long, visible: Boolean): Unit
  @native def nTreeIsVisible(handle: Long): Boolean
  @native def nTreeSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nTreeGetBounds(handle: Long, out: Array[Int]): Unit

  /**
    * Associate a selection-change callback with a tree's native handle.
    * Shares the combo box's SelectionCallback contract. Passing `null` removes
    * a previous registration.
    */
  @native def nTreeSetSelectionChangedCallback(handle: Long, callback: SelectionCallback): Unit

  /**
    * Associate an activation callback with a tree's native handle: the tree
    * reports item activations (a double-click on a node) through it. Its shape
    * mirrors the selection contract — one index, no selection semantics.
    * Passing `null` removes a previous registration.
    */
  @native def nTreeSetActivatedCallback(handle: Long, callback: ActivationCallback): Unit

  /**
    * Select a node in a tree as if the user picked it from the tree, routing
    * the change through the same callback the real selection reaches. For
    * tests.
    */
  @native def nSimulateTreeSelect(handle: Long, index: Int): Unit

  /**
    * Activate a node in a tree as if the user double-clicked it, routing the
    * activation through the same callback the real double-click reaches. For
    * tests.
    */
  @native def nSimulateTreeActivate(handle: Long, index: Int): Unit

  // ---- outline / expandable list (columnar NSBrowser) ----
  // The browser is the tree's flat node model rendered a different way: the
  // handle is the NSBrowser; geometry/visibility live on the enclosing scroll
  // view. Selecting a node reveals its children in the next column (Finder's
  // column view), so the "expand" of a branch is the pick itself and there is
  // no separate expand/collapse state. `nBrowserSetNodes` replaces the whole
  // tree (reloading the browser and clearing the selection), which is also how
  // the initial data arrives right after creation.
  @native def nBrowserCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /** Parallel `labels` / `parents` arrays; replaces the whole tree and clears
    * the selection. */
  @native def nBrowserSetNodes(handle: Long, labels: Array[String], parents: Array[Int]): Unit
  @native def nBrowserGetLabels(handle: Long): Array[String]
  @native def nBrowserGetParents(handle: Long): Array[Int]
  /** An out-of-range index is ignored; a programmatic write stays silent. */
  @native def nBrowserSetSelectedIndex(handle: Long, index: Int): Unit
  /** The flat index of the deepest selected node, or -1 when nothing is. */
  @native def nBrowserGetSelectedIndex(handle: Long): Int
  @native def nBrowserSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nBrowserIsEnabled(handle: Long): Boolean
  @native def nBrowserSetVisible(handle: Long, visible: Boolean): Unit
  @native def nBrowserIsVisible(handle: Long): Boolean
  @native def nBrowserSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nBrowserGetBounds(handle: Long, out: Array[Int]): Unit

  /**
    * Associate a selection-change callback with a browser's native handle.
    * Shares the combo box's SelectionCallback contract. Passing `null` removes
    * a previous registration.
    */
  @native def nBrowserSetSelectionChangedCallback(handle: Long, callback: SelectionCallback): Unit

  /**
    * Select a node in a browser as if the user picked it from the browser,
    * routing the change through the same callback the real selection reaches.
    * For tests.
    */
  @native def nSimulateBrowserSelect(handle: Long, index: Int): Unit

  // ---- image / icon view (NSImageView) ----
  // The handle is the NSImageView; it is attached directly (it scales its image
  // rather than scrolling), so geometry/visibility apply to it itself. The value
  // is the image's BYTES: the original encoded data is kept so `image`
  // round-trips exactly. A click reports through the generic click dispatch the
  // button and search field already use (nSetActionCallback / nSimulateClick),
  // so no new callback machinery is introduced here.
  @native def nImageViewCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /** `bytes` is the encoded image data (e.g. PNG); an empty array clears the
    * image. The original bytes are kept so `nImageViewGetImage` echoes them. */
  @native def nImageViewSetImage(handle: Long, bytes: Array[Byte]): Unit
  @native def nImageViewGetImage(handle: Long): Array[Byte]
  @native def nImageViewSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nImageViewIsEnabled(handle: Long): Boolean
  @native def nImageViewSetVisible(handle: Long, visible: Boolean): Unit
  @native def nImageViewIsVisible(handle: Long): Boolean
  @native def nImageViewSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nImageViewGetBounds(handle: Long, out: Array[Int]): Unit

  // ---- canvas (custom drawing surface) ----
  // The handle is a self-painting NSControl; it is attached directly (it IS the
  // drawing surface, not a scrolling widget), so geometry/visibility apply to
  // it itself. The value is the drawing commands' ENCODED form: the encoded
  // bytes are kept verbatim so `commands` round-trips exactly, and the Scala
  // layer owns the codec. A canvas carries no events of its own — it is a pure
  // display surface — so no callback machinery is introduced here.
  @native def nCanvasCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /** `bytes` is the encoded command stream (the Scala codec's output); an empty
    * array clears the drawing. The original bytes are kept so
    * `nCanvasGetCommands` echoes them back, and a write schedules a repaint. */
  @native def nCanvasSetCommands(handle: Long, bytes: Array[Byte]): Unit
  /** Returns the commands' current bytes (an empty array when nothing is set). */
  @native def nCanvasGetCommands(handle: Long): Array[Byte]
  /** Test helper: force one synchronous paint (drawRect: called directly —
    * AppKit's deferred display never runs without a run loop) and return the
    * cumulative paint count. */
  @native def nCanvasForceRender(handle: Long): Int
  @native def nCanvasSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nCanvasIsEnabled(handle: Long): Boolean
  @native def nCanvasSetVisible(handle: Long, visible: Boolean): Unit
  @native def nCanvasIsVisible(handle: Long): Boolean
  @native def nCanvasSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nCanvasGetBounds(handle: Long, out: Array[Int]): Unit

  // ---- web view (WKWebView) ----
  // The handle is a WKWebView; it is attached directly (it IS the page surface,
  // not a scrolling widget), so geometry/visibility apply to it itself. The
  // value is the page's HTML, kept verbatim so `html` round-trips exactly;
  // writing it also tells WebKit to load the page (fire-and-forget). A web view
  // carries no events of its own here — the page-load completion is an
  // asynchronous, run-loop-driven notification that this bridge's synchronous,
  // run-loop-free test model deliberately leaves out.
  @native def nWebViewCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /** `html` is the page's HTML; an empty string clears the page. The original
    * string is kept so `nWebViewGetHtml` echoes it back. */
  @native def nWebViewSetHtml(handle: Long, html: String): Unit
  /** Returns the page's current HTML (an empty string when nothing is set). */
  @native def nWebViewGetHtml(handle: Long): String
  /** A WKWebView has no native disabled state of its own; the enabled flag is
    * carried on the view and round-tripped (it has no rendering or interaction
    * effect). */
  @native def nWebViewSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nWebViewIsEnabled(handle: Long): Boolean
  @native def nWebViewSetVisible(handle: Long, visible: Boolean): Unit
  @native def nWebViewIsVisible(handle: Long): Boolean
  @native def nWebViewSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nWebViewGetBounds(handle: Long, out: Array[Int]): Unit

  // ---- slider (NSSlider) ----
  // The range, value, orientation and tick marks all round-trip on the
  // control; `value` clamps an out-of-range write to the range.
  @native def nSliderCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nSliderSetMinValue(handle: Long, min: Double): Unit
  @native def nSliderGetMinValue(handle: Long): Double
  @native def nSliderSetMaxValue(handle: Long, max: Double): Unit
  @native def nSliderGetMaxValue(handle: Long): Double
  /** An out-of-range value is clamped to the range, not ignored. */
  @native def nSliderSetValue(handle: Long, value: Double): Unit
  @native def nSliderGetValue(handle: Long): Double
  @native def nSliderSetVertical(handle: Long, vertical: Boolean): Unit
  @native def nSliderIsVertical(handle: Long): Boolean
  @native def nSliderSetNumberOfTickMarks(handle: Long, count: Int): Unit
  @native def nSliderGetNumberOfTickMarks(handle: Long): Int
  @native def nSliderSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nSliderIsEnabled(handle: Long): Boolean
  @native def nSliderSetVisible(handle: Long, visible: Boolean): Unit
  @native def nSliderIsVisible(handle: Long): Boolean
  @native def nSliderSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nSliderGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a value-change callback with a slider's native handle. The
   * slider reports both the value it replaced and the new one. Passing `null`
   * removes a previous registration.
   */
  @native def nSliderSetValueChangedCallback(handle: Long, callback: ValueCallback): Unit

  /**
   * Move a slider's knob to `value` as if the user dragged it there, routing
   * the change through the same callback the real move reaches. For tests.
   */
  @native def nSimulateSliderChange(handle: Long, value: Double): Unit

  // ---- progress bar (NSProgressIndicator) ----
  // The bar is display-only and fires no events. A freshly created bar is
  // determinate; `value` clamps an out-of-range write to the range. Setting
  // `indeterminate` also starts/stops the native animation. `enabled` is
  // remembered intent: the control has no native disabled state.
  @native def nProgressBarCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nProgressBarSetMinValue(handle: Long, min: Double): Unit
  @native def nProgressBarGetMinValue(handle: Long): Double
  @native def nProgressBarSetMaxValue(handle: Long, max: Double): Unit
  @native def nProgressBarGetMaxValue(handle: Long): Double
  /** An out-of-range value is clamped to the range, not ignored. */
  @native def nProgressBarSetValue(handle: Long, value: Double): Unit
  @native def nProgressBarGetValue(handle: Long): Double
  @native def nProgressBarSetIndeterminate(handle: Long, indeterminate: Boolean): Unit
  @native def nProgressBarIsIndeterminate(handle: Long): Boolean
  /** Remembered intent: the control has no native disabled state. */
  @native def nProgressBarSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nProgressBarIsEnabled(handle: Long): Boolean
  @native def nProgressBarSetVisible(handle: Long, visible: Boolean): Unit
  @native def nProgressBarIsVisible(handle: Long): Boolean
  @native def nProgressBarSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nProgressBarGetBounds(handle: Long, out: Array[Int]): Unit

  // ---- spin box / numeric stepper (NSStepper) ----
  // The range, step and value all round-trip on the control; `value` clamps an
  // out-of-range write to the range. The stepper reports value changes through
  // its target/action mechanism, like the slider.
  @native def nSpinBoxCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nSpinBoxSetMinValue(handle: Long, min: Double): Unit
  @native def nSpinBoxGetMinValue(handle: Long): Double
  @native def nSpinBoxSetMaxValue(handle: Long, max: Double): Unit
  @native def nSpinBoxGetMaxValue(handle: Long): Double
  @native def nSpinBoxSetIncrement(handle: Long, increment: Double): Unit
  @native def nSpinBoxGetIncrement(handle: Long): Double
  /** An out-of-range value is clamped to the range, not ignored. */
  @native def nSpinBoxSetValue(handle: Long, value: Double): Unit
  @native def nSpinBoxGetValue(handle: Long): Double
  @native def nSpinBoxSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nSpinBoxIsEnabled(handle: Long): Boolean
  @native def nSpinBoxSetVisible(handle: Long, visible: Boolean): Unit
  @native def nSpinBoxIsVisible(handle: Long): Boolean
  @native def nSpinBoxSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nSpinBoxGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a value-change callback with a spin box's native handle. Shares
   * the slider's ValueCallback contract. Passing `null` removes a previous
   * registration.
   */
  @native def nSpinBoxSetValueChangedCallback(handle: Long, callback: ValueCallback): Unit

  /**
   * Step a spin box's value to `value` as if the user stepped it there, routing
   * the change through the same callback the real step reaches. For tests.
   */
  @native def nSimulateSpinBoxChange(handle: Long, value: Double): Unit

  // ---- date picker (NSDatePicker) ----
  // The picked instant is carried as epoch milliseconds and round-trips
  // exactly; the control holds whatever instant it is given. The picker reports
  // changes through its target/action mechanism, like the slider.
  @native def nDatePickerCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nDatePickerSetValue(handle: Long, millis: Long): Unit
  @native def nDatePickerGetValue(handle: Long): Long
  @native def nDatePickerSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nDatePickerIsEnabled(handle: Long): Boolean
  @native def nDatePickerSetVisible(handle: Long, visible: Boolean): Unit
  @native def nDatePickerIsVisible(handle: Long): Boolean
  @native def nDatePickerSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nDatePickerGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a date-change callback with a date picker's native handle. The
   * picker reports both the instant it replaced and the new one, as epoch
   * milliseconds. Passing `null` removes a previous registration.
   */
  @native def nDatePickerSetValueChangedCallback(handle: Long, callback: DateCallback): Unit

  /**
   * Pick `millis` in a date picker as if the user chose it, routing the change
   * through the same callback the real pick reaches. For tests.
   */
  @native def nSimulateDatePickerChange(handle: Long, millis: Long): Unit

  // ---- colour well (NSColorWell) ----
  // The colour is carried as its sRGB components (red, green, blue, alpha),
  // each in the 0.0-1.0 range; they round-trip exactly. The well reports colour
  // changes through its target/action mechanism, like the slider.
  @native def nColorWellCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nColorWellSetColor(handle: Long, red: Double, green: Double, blue: Double, alpha: Double): Unit
  /** Writes {red, green, blue, alpha} into the supplied array. */
  @native def nColorWellGetColor(handle: Long, out: Array[Double]): Unit
  @native def nColorWellSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nColorWellIsEnabled(handle: Long): Boolean
  @native def nColorWellSetVisible(handle: Long, visible: Boolean): Unit
  @native def nColorWellIsVisible(handle: Long): Boolean
  @native def nColorWellSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nColorWellGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a colour-change callback with a colour well's native handle. Each
   * callback argument is a 4-element array of sRGB components (red, green,
   * blue, alpha). Passing `null` removes a previous registration.
   */
  @native def nColorWellSetColorChangedCallback(handle: Long, callback: ColorCallback): Unit

  /**
   * Change a colour well's colour as if the user picked it, routing the change
   * through the same callback the real change reaches. For tests.
   */
  @native def nSimulateColorWellChange(handle: Long, red: Double, green: Double, blue: Double, alpha: Double): Unit

  // ---- font chooser (font panel + a button that shows the font) ----
  // The font is carried as its family (a string) and point size (a double). The
  // chooser opens the toolkit's font panel; a change arrives through the
  // target/action path, like the other controls.
  @native def nFontChooserCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nFontChooserSetFamily(handle: Long, family: String): Unit
  @native def nFontChooserGetFamily(handle: Long): String
  @native def nFontChooserSetFontSize(handle: Long, size: Double): Unit
  @native def nFontChooserGetFontSize(handle: Long): Double
  @native def nFontChooserSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nFontChooserIsEnabled(handle: Long): Boolean
  @native def nFontChooserSetVisible(handle: Long, visible: Boolean): Unit
  @native def nFontChooserIsVisible(handle: Long): Boolean
  @native def nFontChooserSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nFontChooserGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a font-change callback with a font chooser's native handle. The
   * callback reports both the font it replaced and the new one, as a family
   * string and a point size. Passing `null` removes a previous registration.
   */
  @native def nFontChooserSetFontChangedCallback(handle: Long, callback: FontCallback): Unit

  /** Open the toolkit's font chooser so the user can pick a font. */
  @native def nFontChooserShowChooser(handle: Long): Unit

  /**
   * Change a font chooser's font as if the user picked it, routing the change
   * through the same callback the real change reaches. For tests.
   */
  @native def nSimulateFontChooserChange(handle: Long, family: String, size: Double): Unit

  // ---- file chooser (open/save panels) ----
  // The chooser holds the path of the file that was picked (the empty string
  // when nothing has been picked). A pick arrives through the target/action
  // path, like the other controls.
  @native def nFileChooserCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /**
   * The folder chooser: the same control, but its panel picks directories
   * instead of files. Everything else is shared with the file chooser.
   */
  @native def nFolderChooserCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /**
   * The save chooser: the same control, but its panel is a save panel.
   * Everything else is shared with the file chooser.
   */
  @native def nSaveChooserCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nFileChooserSetPath(handle: Long, path: String): Unit
  @native def nFileChooserGetPath(handle: Long): String
  @native def nFileChooserSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nFileChooserIsEnabled(handle: Long): Boolean
  @native def nFileChooserSetVisible(handle: Long, visible: Boolean): Unit
  @native def nFileChooserIsVisible(handle: Long): Boolean
  @native def nFileChooserSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nFileChooserGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a file-chosen callback with a file chooser's native handle. The
   * callback reports the path of the file that was picked. Passing `null`
   * removes a previous registration.
   */
  @native def nFileChooserSetFileChosenCallback(handle: Long, callback: FileCallback): Unit

  /** Open the toolkit's file chooser so the user can pick a file. */
  @native def nFileChooserShowChooser(handle: Long): Unit

  /**
   * Pick `path` in a file chooser as if the user chose it, routing the change
   * through the same callback the real pick reaches. For tests.
   */
  @native def nSimulateFileChooserChange(handle: Long, path: String): Unit

  // ---- dialog windows (modal / modeless) ----
  // A dialog is a top-level window shown modelessly (nDialogOpen) or modally
  // (nDialogExec), and dismissed with a result code (nDialogDismiss). The
  // handle is the dialog's window; the dismissal arrives through the same
  // target/action path as the other controls.
  @native def nDialogCreate(title: String, x: Int, y: Int, w: Int, h: Int): Long
  /** Show the dialog modelessly and return (orderFront, made key). */
  @native def nDialogOpen(handle: Long): Unit
  /**
   * Run the dialog modally; blocks until the dialog is dismissed and returns
   * the code the dismissal reported.
   */
  @native def nDialogExec(handle: Long): Int
  /** Dismiss the dialog with `code`, hiding it and firing the dismiss callback. */
  @native def nDialogDismiss(handle: Long, code: Int): Unit
  @native def nDialogSetTitle(handle: Long, title: String): Unit
  @native def nDialogTitle(handle: Long): String
  @native def nDialogIsVisible(handle: Long): Boolean
  /** Show / hide the dialog without dismissing it (orderFront / orderOut). */
  @native def nDialogSetVisible(handle: Long, visible: Boolean): Unit
  @native def nDialogSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nDialogGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a dismiss callback with a dialog's native handle. The callback
   * reports the dismissal code. Passing `null` removes a previous registration.
   */
  @native def nDialogSetDismissCallback(handle: Long, callback: DialogCallback): Unit

  /**
   * Dismiss `code` as if the dialog had been dismissed, routing the dismissal
   * through the same callback the real dismissal reaches. For tests.
   */
  @native def nSimulateDialogDismiss(handle: Long, code: Int): Unit

  // ---- alert / message box (NSAlert) ----
  // An alert is a message box: a message, an optional informative sub-line and
  // a row of buttons, shown modally. The handle is the NSAlert; exec returns
  // the clicked button's index (0-based, in the order the buttons were added).
  @native def nAlertCreate(message: String, informativeText: String, buttons: Array[String]): Long
  @native def nAlertGetMessage(handle: Long): String
  @native def nAlertSetMessage(handle: Long, message: String): Unit
  @native def nAlertGetInformativeText(handle: Long): String
  @native def nAlertSetInformativeText(handle: Long, text: String): Unit
  /** The button titles, in the order they were added. */
  @native def nAlertGetButtons(handle: Long): Array[String]
  /**
   * Run the alert modally; blocks until a button is clicked and returns that
   * button's index (0-based).
   */
  @native def nAlertExec(handle: Long): Int

  /**
   * Associate a button callback with an alert's native handle. The callback
   * reports the clicked button's index. Passing `null` removes a previous
   * registration.
   */
  @native def nAlertSetButtonCallback(handle: Long, callback: AlertCallback): Unit

  /**
   * Click `index` as if the user had clicked it, routing the click through the
   * same callback the real click reaches. For tests.
   */
  @native def nSimulateAlertButton(handle: Long, index: Int): Unit

  // ---- menu bar (application menu) ----
  // On macOS the menu bar is application-global: nMenuBarCreate builds an
  // NSMenu and installs it as NSApp.mainMenu, the one bar every window shares.
  // The bar's handle is its NSMenu; a top-level menu's handle is its
  // NSMenuItem, which carries an initially empty submenu.
  @native def nMenuBarCreate(): Long
  /** Appends a top-level menu named `title` to the bar and returns its handle. */
  @native def nMenuBarAddMenu(handle: Long, title: String): Long
  /** Removes a top-level menu from the bar; a menu the bar does not hold is left alone. */
  @native def nMenuBarRemoveMenu(handle: Long, menu: Long): Unit
  /** The number of top-level menus the bar currently holds. */
  @native def nMenuBarGetMenuCount(handle: Long): Int
  /** A top-level menu's title. */
  @native def nMenuGetTitle(handle: Long): String
  @native def nMenuSetTitle(handle: Long, title: String): Unit
  /** Sets the title of a top-level menu's submenu — the label the bar renders
    * for the application menu. */
  @native def nMenuSetSubmenuTitle(handle: Long, title: String): Unit

  // ---- menu items ----
  // The dropdown of a top-level menu is the submenu of its NSMenuItem; each add
  // function appends a new NSMenuItem to that submenu and returns its handle.
  @native def nMenuAddItem(menu: Long, title: String): Long
  /** Appends a separator line. */
  @native def nMenuAddSeparator(menu: Long): Long
  /** Appends a tickable check item with the given initial state. */
  @native def nMenuAddCheckItem(menu: Long, title: String, checked: Boolean): Long
  /** Appends a radio item; the group's exclusivity is enforced on the Scala side. */
  @native def nMenuAddRadioItem(menu: Long, title: String, selected: Boolean): Long
  /** Removes an item from the menu's submenu; an absent item is left alone. */
  @native def nMenuRemoveItem(menu: Long, item: Long): Unit
  /** The number of items the menu's submenu currently holds. */
  @native def nMenuGetItemCount(menu: Long): Int
  /** A menu item's title. */
  @native def nMenuItemGetTitle(handle: Long): String
  @native def nMenuItemSetTitle(handle: Long, title: String): Unit
  /** A check / radio item's tick state. */
  @native def nMenuItemGetChecked(handle: Long): Boolean
  @native def nMenuItemSetChecked(handle: Long, checked: Boolean): Unit
  /** Associate a ToggleCallback with a check / radio menu item; NULL removes it. */
  @native def nMenuItemSetStateChangedCallback(handle: Long, callback: ToggleCallback): Unit
  /** Toggle a check menu item as if the user clicked it. For tests. */
  @native def nSimulateMenuToggle(handle: Long): Unit
  /** Select a radio menu item as if the user clicked it. For tests. */
  @native def nSimulateMenuSelect(handle: Long): Unit

  // ---- submenus ----
  // A submenu is a menu item carrying its own submenu, appended to the parent
  // menu's dropdown; the returned handle is that item, which the menu and menu
  // item functions above then serve unchanged (they operate on the carrier's
  // submenu). A submenu lives for the lifetime of the menu bar.
  /** Appends a submenu named `title` to the menu and returns its handle. */
  @native def nMenuAddSubmenu(menu: Long, title: String): Long

  // ---- standard menu item actions & key equivalents ----
  // A standard action item carries no action target of its own: its action is
  // one of AppKit's responder-chain editing selectors, routed to the window's
  // first responder, which also decides the item's enabled state.
  /**
   * Turn the item into a standard editing action. Recognized names: "undo",
   * "redo", "cut", "copy", "paste", "selectAll"; an unrecognized name leaves
   * the item unchanged.
   */
  @native def nMenuItemSetStandardAction(handle: Long, action: String): Unit
  /** The item's standard action name, or "" when it carries none. For tests. */
  @native def nMenuItemGetActionName(handle: Long): String
  /**
   * Set the item's keyboard shortcut: the characters typed with the modifiers
   * held (a osui.common.KeyModifiers bitmask). An empty `chars` removes it.
   */
  @native def nMenuItemSetKeyEquivalent(handle: Long, chars: String, modifiers: Int): Unit

  // ---- view reparent ----
  // Move a widget to another container or window after creation: detach it
  // from its current superview and re-attach it under the new parent (a
  // window's content view or another view). Scala-side child bookkeeping of
  // the old and new parents is the caller's concern.
  @native def nViewReparent(view: Long, parent: Long): Unit

  // ---- view autoresizing ----
  // Set the autoresizing mask that decides how the widget's view follows its
  // superview's resize — the NSViewAutoresizingMask bits (a bit set makes that
  // margin or dimension flexible, a bit unset keeps it fixed; see
  // osui.ui.Autoresize). The mask is applied to the view the parent actually
  // holds: for a widget whose handle is an inner view (a text area's text
  // view), the walk climbs past the clip and scroll views to the outermost
  // view of the chain.
  @native def nViewSetAutoresizingMask(handle: Long, mask: Int): Unit

  // ---- context menu (pop-up menu) ----
  // A context menu is the same shape as a menu-bar menu — an NSMenuItem
  // carrying a submenu — but it is installed in no bar: it pops up where the
  // user asks for it. The menu item functions above serve it unchanged (they
  // operate on the carrier's submenu); the functions here are the only
  // context-menu-specific surface. nContextMenuAttach is the right-click hook:
  // it installs the menu on the widget's view, and a right-click (control-
  // click) on that view pops it up. A widget whose handle is not a view (an
  // alert) has no view to carry a menu, so attaching to it is a no-op.
  @native def nContextMenuCreate(): Long
  /** Attach the menu to the widget's view; a `menu` of 0 detaches it. */
  @native def nContextMenuAttach(handle: Long, menu: Long): Unit
  /** Whether a context menu is currently attached to the widget's view. */
  @native def nContextMenuIsAttached(handle: Long): Boolean
  /** Pop the menu up at (`x`, `y`), blocking until it is dismissed. */
  @native def nContextMenuPopUp(handle: Long, x: Int, y: Int): Unit

  // ---- toggle / switch button (NSSwitch) ----
  // A switch button is a check box in all but appearance: the same on/off state
  // and the same toggle event, rendered as a sliding switch. It carries no title
  // and has no true mixed state: a Mixed write settles as On.
  @native def nSwitchButtonCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nSwitchButtonSetState(handle: Long, state: Int): Unit
  @native def nSwitchButtonGetState(handle: Long): Int
  @native def nSwitchButtonSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nSwitchButtonIsEnabled(handle: Long): Boolean
  @native def nSwitchButtonSetVisible(handle: Long, visible: Boolean): Unit
  @native def nSwitchButtonIsVisible(handle: Long): Boolean
  @native def nSwitchButtonSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nSwitchButtonGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a toggle callback with a switch button's native handle. Shares
   * the check box's ToggleCallback contract. Passing `null` removes a previous
   * registration.
   */
  @native def nSwitchButtonSetStateChangedCallback(handle: Long, callback: ToggleCallback): Unit

  /**
   * Toggle a switch button as if the user clicked it, routing the change through
   * the same callback the real toggle reaches. For tests.
   */
  @native def nSimulateSwitchButtonToggle(handle: Long): Unit

  // ---- segmented control (NSSegmentedControl) ----
  // A row of labelled segments of which the user picks exactly one. Selection
  // is reported through the same SelectionCallback contract as the combo box /
  // list box, because a segmented control reports the same SelectionChangeEvent.
  // A fresh control selects nothing (-1); an out-of-range index is ignored.
  @native def nSegmentedControlCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nSegmentedControlSetSegments(handle: Long, segments: Array[String]): Unit
  @native def nSegmentedControlGetSegments(handle: Long): Array[String]
  @native def nSegmentedControlGetSelectedIndex(handle: Long): Int
  @native def nSegmentedControlSetSelectedIndex(handle: Long, index: Int): Unit
  @native def nSegmentedControlSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nSegmentedControlIsEnabled(handle: Long): Boolean
  @native def nSegmentedControlSetVisible(handle: Long, visible: Boolean): Unit
  @native def nSegmentedControlIsVisible(handle: Long): Boolean
  @native def nSegmentedControlSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nSegmentedControlGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a selection callback with a segmented control's native handle.
   * Shares the combo box / list box SelectionCallback contract. Passing `null`
   * removes a previous registration.
   */
  @native def nSegmentedControlSetSelectionChangedCallback(handle: Long, callback: SelectionCallback): Unit

  /**
   * Select a segment as if the user picked it, routing the change through the
   * same callback the real pick reaches. For tests.
   */
  @native def nSimulateSegmentedControlSelect(handle: Long, index: Int): Unit

  // ---- rating / star control (composite: a row of star buttons) ----
  // AppKit has no dedicated rating control, so the bridge builds one from a
  // row of star buttons in a container view. The rating is an Int (0 = unrated,
  // 1..maxRating = that many stars lit); an out-of-range write is clamped into
  // 0..maxRating. It reports through its own RatingCallback contract, because a
  // rating is neither a toggle nor a selection.
  @native def nRatingControlCreate(parent: Long, x: Int, y: Int, w: Int, h: Int, maxRating: Int): Long
  @native def nRatingControlGetRating(handle: Long): Int
  @native def nRatingControlSetRating(handle: Long, rating: Int): Unit
  @native def nRatingControlSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nRatingControlIsEnabled(handle: Long): Boolean
  @native def nRatingControlSetVisible(handle: Long, visible: Boolean): Unit
  @native def nRatingControlIsVisible(handle: Long): Boolean
  @native def nRatingControlSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nRatingControlGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a rating callback with a rating control's native handle. Passing
   * `null` removes a previous registration.
   */
  @native def nRatingControlSetRatingChangedCallback(handle: Long, callback: RatingCallback): Unit

  /**
   * Rate `rating` stars as if the user clicked that star, routing the change
   * through the same callback the real click reaches. For tests.
   */
  @native def nSimulateRatingControlChange(handle: Long, rating: Int): Unit

  // ---- timer / periodic callback ----
  // A timer is headless — no view, no geometry, no parent: it is a periodic
  // callback, not a widget. A GCD dispatch-source timer (AppKit's `NSTimer`
  // only fires from a run loop; a GCD timer is driven by GCD's own threads and
  // fires without one — probe-verified). A fresh timer starts suspended:
  // `start` is what makes it tick, and the first tick lands a full interval
  // after `start` (the native layer re-arms the deadline — probe-verified).
  // The interval is fixed at creation; a non-positive interval clamps to 1 ms.
  // It reports through its own TickCallback contract, because a tick is neither
  // a click nor a value change, and the tick fires on the timer's own dispatch
  // queue, not the UI thread.
  @native def nTimerCreate(intervalMs: Int): Long
  @native def nTimerStart(handle: Long): Unit
  @native def nTimerStop(handle: Long): Unit
  @native def nTimerIsRunning(handle: Long): Boolean

  /**
   * Associate a tick callback with a timer's native handle. Passing `null`
   * removes a previous registration.
   */
  @native def nTimerSetTickCallback(handle: Long, callback: TickCallback): Unit

  // ---- accessibility (labels, roles) ----
  // The accessibility label / role hooks are shared by every widget: the handle
  // is any widget's native object (an NSView, an NSControl or an NSWindow), and
  // the accessibility selectors are read and written generically, so one pair of
  // functions serves every widget. A fresh widget's role is "AXUnknown" and its
  // label is empty (probe-verified); both round-trip exactly.
  /** The widget's accessibility label (empty when none is set). */
  @native def nAccessibilityGetLabel(handle: Long): String
  /** Set the widget's accessibility label. */
  @native def nAccessibilitySetLabel(handle: Long, label: String): Unit
  /** The widget's accessibility role (e.g. "AXButton"; "AXUnknown" by default). */
  @native def nAccessibilityGetRole(handle: Long): String
  /** Set the widget's accessibility role. */
  @native def nAccessibilitySetRole(handle: Long, role: String): Unit

  // ---- search field (NSSearchField) ----
  // A search field is a text field whose distinctive behaviour is the submit:
  // the user types a query and submits it (presses Return). It reuses the text
  // field's text-change machinery (the same OsuiTextTarget observer, the same
  // g_texts table and TextChangeCallback contract) and the button's action
  // machinery (the generic nSetActionCallback / g_cbs table and ActionCallback
  // contract) for the submit, because a search reports the same events. A
  // fresh field starts empty.
  @native def nSearchFieldCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nSearchFieldGetText(handle: Long): String
  @native def nSearchFieldSetText(handle: Long, text: String): Unit
  @native def nSearchFieldGetPlaceholder(handle: Long): String
  @native def nSearchFieldSetPlaceholder(handle: Long, placeholder: String): Unit
  @native def nSearchFieldIsEditable(handle: Long): Boolean
  @native def nSearchFieldSetEditable(handle: Long, editable: Boolean): Unit
  @native def nSearchFieldSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nSearchFieldIsEnabled(handle: Long): Boolean
  @native def nSearchFieldSetVisible(handle: Long, visible: Boolean): Unit
  @native def nSearchFieldIsVisible(handle: Long): Boolean
  @native def nSearchFieldSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nSearchFieldGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a text-change callback with a search field's native handle.
   * Shares the text field's TextChangeCallback contract. Passing `null` removes
   * a previous registration.
   */
  @native def nSearchFieldSetTextChangeCallback(handle: Long, callback: TextChangeCallback): Unit

  /**
   * Replace the field's contents and report it as a user edit, routing the
   * change through the same callback the real typing path reaches. For tests.
   */
  @native def nSimulateSearchFieldEdit(handle: Long, text: String): Unit

  /**
   * Submit the field as if the user pressed Return, routing the activation
   * through the same action callback the real submit reaches. For tests.
   */
  @native def nSimulateSearchFieldSearch(handle: Long): Unit

  // ---- panel (container) ----
  // A panel is the generic container: a plain NSBox placed inside a window (or
  // another container) that adopts child widgets as subviews. It fires no
  // events of its own. `enabled` is the user intent remembered natively: the
  // NSBox is an NSView, not an NSControl, so it has no native disabled state.
  @native def nPanelCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nPanelSetBackground(handle: Long, red: Double, green: Double, blue: Double, alpha: Double): Unit
  @native def nPanelSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nPanelIsEnabled(handle: Long): Boolean
  @native def nPanelSetVisible(handle: Long, visible: Boolean): Unit
  @native def nPanelIsVisible(handle: Long): Boolean
  @native def nPanelSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nPanelGetBounds(handle: Long, out: Array[Int]): Unit

  // ---- group box (titled container) ----
  // A group box is a panel in all but appearance: the same NSBox, but its
  // border carries a title. Only creation and the title differ from the panel.
  @native def nGroupBoxCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nGroupBoxSetTitle(handle: Long, title: String): Unit
  @native def nGroupBoxGetTitle(handle: Long): String
  @native def nGroupBoxSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nGroupBoxIsEnabled(handle: Long): Boolean
  @native def nGroupBoxSetVisible(handle: Long, visible: Boolean): Unit
  @native def nGroupBoxIsVisible(handle: Long): Boolean
  @native def nGroupBoxSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nGroupBoxGetBounds(handle: Long, out: Array[Int]): Unit

  // ---- stack / card layout (NSStackView) ----
  // A stack is a container that shows exactly one of its children (a card) at a
  // time. The handle is the NSStackView. `enabled` is the user intent remembered
  // natively: the NSStackView is an NSView, not an NSControl, so it has no
  // native disabled state. The selected index is tracked natively (AppKit
  // exposes no selection accessor); an out-of-range write is ignored.
  @native def nStackCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /** Parents `card` into the stack as a hidden card; a no-op if it is already one. */
  @native def nStackAddCard(handle: Long, card: Long): Unit
  /** Detaches `card` from the stack, re-syncing the remembered selection. */
  @native def nStackRemoveCard(handle: Long, card: Long): Unit
  @native def nStackGetSelectedIndex(handle: Long): Int
  /** An out-of-range index is ignored. */
  @native def nStackSetSelectedIndex(handle: Long, index: Int): Unit
  @native def nStackSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nStackIsEnabled(handle: Long): Boolean
  @native def nStackSetVisible(handle: Long, visible: Boolean): Unit
  @native def nStackIsVisible(handle: Long): Boolean
  @native def nStackSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nStackGetBounds(handle: Long, out: Array[Int]): Unit

  // ---- flow layout container ----
  // A flow lays its children out in rows, wrapping a child that no longer fits
  // the container's width onto a new row beneath it. Every child keeps its own
  // size; the flow only positions the children. `enabled` is the user intent
  // remembered natively (the view is an NSView, not an NSControl).
  @native def nFlowCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nFlowSetSpacing(handle: Long, spacing: Int): Unit
  @native def nFlowGetSpacing(handle: Long): Int
  @native def nFlowSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nFlowIsEnabled(handle: Long): Boolean
  @native def nFlowSetVisible(handle: Long, visible: Boolean): Unit
  @native def nFlowIsVisible(handle: Long): Boolean
  @native def nFlowSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nFlowGetBounds(handle: Long, out: Array[Int]): Unit
  /** Parents `child` into the flow and re-lays it out; a no-op if already one. */
  @native def nFlowAddChild(handle: Long, child: Long): Unit
  /** Detaches `child` from the flow and re-lays it out. */
  @native def nFlowRemoveChild(handle: Long, child: Long): Unit

  // ---- grid layout container ----
  // A grid arranges its children in a fixed number of columns, row by row; the
  // cells are uniform (as large as the largest child) and every child keeps its
  // own size, placed at the top-left of its cell. `enabled` is the user intent
  // remembered natively (the view is an NSView, not an NSControl).
  @native def nGridCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /** A value below 1 is clamped to 1 — a grid with no columns has nowhere to
    * put a child. */
  @native def nGridSetColumns(handle: Long, columns: Int): Unit
  @native def nGridGetColumns(handle: Long): Int
  @native def nGridSetSpacing(handle: Long, spacing: Int): Unit
  @native def nGridGetSpacing(handle: Long): Int
  @native def nGridSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nGridIsEnabled(handle: Long): Boolean
  @native def nGridSetVisible(handle: Long, visible: Boolean): Unit
  @native def nGridIsVisible(handle: Long): Boolean
  @native def nGridSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nGridGetBounds(handle: Long, out: Array[Int]): Unit
  /** Parents `child` into the grid and re-lays it out; a no-op if already one. */
  @native def nGridAddChild(handle: Long, child: Long): Unit
  /** Detaches `child` from the grid and re-lays it out. */
  @native def nGridRemoveChild(handle: Long, child: Long): Unit

  // ---- border layout container ----
  // A border places its children into five named regions around the edges of
  // the container (north / south / east / west / centre). Each region holds at
  // most one child; adding to an occupied region replaces the one already
  // there. The regions size themselves around the children they hold.
  // `enabled` is the user intent remembered natively (the view is an NSView,
  // not an NSControl).
  @native def nBorderCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nBorderSetSpacing(handle: Long, spacing: Int): Unit
  @native def nBorderGetSpacing(handle: Long): Int
  @native def nBorderSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nBorderIsEnabled(handle: Long): Boolean
  @native def nBorderSetVisible(handle: Long, visible: Boolean): Unit
  @native def nBorderIsVisible(handle: Long): Boolean
  @native def nBorderSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nBorderGetBounds(handle: Long, out: Array[Int]): Unit
  /**
   * Parents `child` into `region` and re-lays it out. `region` is an
   * osui.common.BorderRegion jniValue.
   */
  @native def nBorderAddChild(handle: Long, child: Long, region: Int): Unit
  /** Detaches `child` from the border and re-lays it out. */
  @native def nBorderRemoveChild(handle: Long, child: Long): Unit

  // ---- scrollable content container ----
  // A scroller is a container whose content scrolls when it outgrows the
  // visible area: an NSScrollView whose document view is the content. It holds
  // at most one piece of content (adding a second replaces the one already
  // there), and the content keeps its own size — the size of the scrollable
  // area. The handle is the scroll view. `enabled` is the user intent
  // remembered natively (the scroll view is an NSView, not an NSControl). It
  // fires no events of its own.
  @native def nScrollerCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nScrollerSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nScrollerIsEnabled(handle: Long): Boolean
  @native def nScrollerSetVisible(handle: Long, visible: Boolean): Unit
  @native def nScrollerIsVisible(handle: Long): Boolean
  @native def nScrollerSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nScrollerGetBounds(handle: Long, out: Array[Int]): Unit
  /** Adopts `child` as the scroller's content, replacing any content it
    * already holds. */
  @native def nScrollerAddChild(handle: Long, child: Long): Unit
  /** Detaches the scroller's content, if it is `child`. */
  @native def nScrollerRemoveChild(handle: Long, child: Long): Unit

  // ---- collapsible / disclosure section ----
  // A section is a container whose children are shown when the section is
  // expanded and hidden when it is collapsed: a header NSButton (a disclosure
  // chevron beside the title) on top of a plain NSView. Clicking the header
  // flips the state and fires the toggle event the check box / switch / radio
  // share (expanded = On, collapsed = Off). The handle is the section view.
  // `enabled` is the user intent remembered natively (the view is an NSView,
  // not an NSControl); it is applied to the header so a disabled section cannot
  // be clicked.
  @native def nSectionCreate(parent: Long, title: String, x: Int, y: Int, w: Int, h: Int): Long
  @native def nSectionSetTitle(handle: Long, title: String): Unit
  /** Reads back the title shown in the disclosure header. */
  @native def nSectionGetTitle(handle: Long): String
  @native def nSectionSetExpanded(handle: Long, expanded: Boolean): Unit
  @native def nSectionIsExpanded(handle: Long): Boolean
  @native def nSectionSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nSectionIsEnabled(handle: Long): Boolean
  @native def nSectionSetVisible(handle: Long, visible: Boolean): Unit
  @native def nSectionIsVisible(handle: Long): Boolean
  @native def nSectionSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nSectionGetBounds(handle: Long, out: Array[Int]): Unit
  /** Parents `child` into the section; hidden when the section is collapsed. */
  @native def nSectionAddChild(handle: Long, child: Long): Unit
  /** Detaches `child` from the section, if it is a child. */
  @native def nSectionRemoveChild(handle: Long, child: Long): Unit
  /**
   * Associate a toggle callback with a section's native handle. Shares the
   * check box's ToggleCallback contract. Passing `null` removes a previous
   * registration.
   */
  @native def nSectionSetStateChangedCallback(handle: Long, callback: ToggleCallback): Unit
  /**
   * Toggle a section as if the user clicked its header, routing the change
   * through the same callback the real click reaches. For tests.
   */
  @native def nSimulateSectionToggle(handle: Long): Unit

  // ---- split pane (NSSplitView) ----
  // A split pane is a container that divides its area into panes separated by
  // a divider the user can drag. The handle is the NSSplitView. The orientation
  // is fixed at creation: Horizontal (panes side by side) is a vertical split
  // view in AppKit terms, Vertical (panes stacked) the opposite. `enabled` is
  // the user intent remembered natively (the NSSplitView is an NSView, not an
  // NSControl). The divider position is measured from the leading edge — the
  // left edge when Horizontal, the top edge when Vertical (the split view is
  // flipped, probe-verified); it reads as 0 and writes are ignored when the
  // split view holds fewer than two panes, and a position the panes cannot
  // honour is clamped, as dragging the divider there would be.
  @native def nSplitPaneCreate(
      parent: Long, x: Int, y: Int, w: Int, h: Int, orientation: Int
  ): Long
  /** Parents `pane` into the split view and re-tiles the panes. */
  @native def nSplitPaneAddPane(handle: Long, pane: Long): Unit
  /** Detaches `pane` from the split view and re-tiles the remaining panes. */
  @native def nSplitPaneRemovePane(handle: Long, pane: Long): Unit
  /** The position of the first divider; 0 when fewer than two panes. */
  @native def nSplitPaneGetDividerPosition(handle: Long): Int
  /** A position the panes cannot honour is clamped; ignored with <2 panes. */
  @native def nSplitPaneSetDividerPosition(handle: Long, position: Int): Unit
  @native def nSplitPaneSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nSplitPaneIsEnabled(handle: Long): Boolean
  @native def nSplitPaneSetVisible(handle: Long, visible: Boolean): Unit
  @native def nSplitPaneIsVisible(handle: Long): Boolean
  @native def nSplitPaneSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nSplitPaneGetBounds(handle: Long, out: Array[Int]): Unit

  // ---- toolbar (NSToolbar) ----
  // A toolbar is window-attached, not view-parented: the handle is the
  // NSToolbar, attached with window.toolbar (the window retains it). NSToolbar
  // is delegate-driven — its items are read-only and come from the delegate's
  // hooks, so a delegate target owns the item list; the toolbar's own
  // `delegate` property is weak, so that target keeps itself alive by its own
  // retain. Item clicks route through the generic click dispatcher (the same
  // one a button and a menu item use) — no new callback machinery.
  @native def nToolbarCreate(window: Long): Long
  /** Appends a bordered, clickable item titled `title` and returns its handle. */
  @native def nToolbarAddItem(handle: Long, title: String): Long
  /** Removes an item the toolbar holds; one it does not hold is left alone. */
  @native def nToolbarRemoveItem(handle: Long, item: Long): Unit
  /** The number of items the toolbar currently holds. */
  @native def nToolbarGetItemCount(handle: Long): Int
  /** The toolbar's own visibility (an item's `visible` is read-only). */
  @native def nToolbarSetVisible(handle: Long, visible: Boolean): Unit
  @native def nToolbarIsVisible(handle: Long): Boolean
  /** An item's title — the label the toolbar shows for it. */
  @native def nToolbarItemGetTitle(handle: Long): String
  @native def nToolbarItemSetTitle(handle: Long, title: String): Unit

  // ---- status bar (composite: a bottom strip in the window) ----
  // AppKit has no dedicated per-window status bar, so the bridge builds one
  // from a container view pinned to the bottom of the window's content view
  // holding a label that carries the message (the same composite trick the
  // rating control uses). The handle is the container; the message label is
  // the container's only subview and is found by looking that subview up, so
  // no target or registry entry is needed. The status bar carries no state of
  // its own and fires no events — the message is a silent, programmatic write.
  /** Creates the strip attached to `window`, spanning its width at the bottom. */
  @native def nStatusBarCreate(window: Long): Long
  /** The message the bar shows, read off the label's string value. */
  @native def nStatusBarGetMessage(handle: Long): String
  /** Replaces the message (a silent, programmatic write). */
  @native def nStatusBarSetMessage(handle: Long, message: String): Unit
  /** The strip's own visibility (hiding it hides the whole strip). */
  @native def nStatusBarSetVisible(handle: Long, visible: Boolean): Unit
  @native def nStatusBarIsVisible(handle: Long): Boolean

  // ---- viewport (composite: a scroll surface filling the window) ----
  // A viewport is a window-attached scroll surface: an NSScrollView attached to
  // the window's content view and pinned to fill it (by its autoresizing mask),
  // so it carries no geometry of its own. It is distinct from the scroller (a
  // parented scrollable content container): the viewport belongs to the window
  // and fills it. The handle is the NSScrollView — a plain one, with no subclass,
  // target or registry entry — so the disposal module's generic view branch
  // releases it. The viewport holds at most one piece of content, adopted as the
  // scroll view's document view (the scroller's mechanism), and fires no events
  // of its own.
  /** Creates the scroll surface attached to `window`, filling its content view. */
  @native def nViewportCreate(window: Long): Long
  /** Adopts `child` as the content the viewport scrolls, replacing any held. */
  @native def nViewportSetContent(handle: Long, child: Long): Unit
  /** Detaches the content, if it is `child` (the content view is left alive). */
  @native def nViewportRemoveContent(handle: Long, child: Long): Unit
  /** The surface's own visibility (hiding it hides the whole viewport). */
  @native def nViewportSetVisible(handle: Long, visible: Boolean): Unit
  @native def nViewportIsVisible(handle: Long): Boolean

  // ---- screens (environment: the connected display surfaces) ----
  // A screen is an environment fact, not a widget: AppKit owns the NSScreen
  // objects and there is no handle to hold — every read is an index into
  // [NSScreen screens], guarded (an out-of-range index reads as an empty
  // name, a zero frame, a scale of 1.0 and not-main). The Scala side
  // snapshots the values it reads. The window query resolves a window's
  // screen to its index in the same enumeration, so the two share one
  // ordering. Placement is the caller's: AppKit has no setScreen: on NSWindow
  // (probe-verified — an unrecognized selector), so a window is moved onto a
  // screen by setting its frame within that screen's frame; [window screen]
  // tracks the frame.
  /** The number of connected screens. */
  @native def nScreensCount(): Int
  /** The name of the screen at `index`, or the empty string. */
  @native def nScreensGetName(index: Int): String
  /** Writes {x, y, width, height} of the screen at `index` into `out`. */
  @native def nScreensGetBounds(index: Int, out: Array[Int]): Unit
  /** The screen's backing scale factor (pixels per point), or 1.0. */
  @native def nScreensGetScaleFactor(index: Int): Double
  /** Whether the screen at `index` hosts the menu bar. */
  @native def nScreensIsMain(index: Int): Boolean
  /** The index of the screen `window` is on, or -1 when it has none. */
  @native def nWindowScreenIndex(window: Long): Int

  // ---- calendar view (composite: a month grid of day buttons) ----
  // AppKit has no calendar view (probe-verified: the NSCalendarView header is
  // absent from every SDK and the class is not registered at runtime), so the
  // bridge builds one from a composite widget (the same trick the rating
  // control uses): a container view — the handle — holding a month header
  // (previous / next buttons and a month label), a row of weekday labels and a
  // 7×6 grid of day buttons tagged with their 0-based cell index. The grid is
  // laid out by deterministic Gregorian arithmetic (weeks start on Sunday);
  // the selected day is drawn in the pushed-on state. A day click is a date
  // change and reports through the shared date-change dispatch (the date
  // picker's registration table), carrying both the instant it replaced and
  // the new one; a programmatic write is silent. Month navigation moves the
  // display only and reports nothing.
  /** Creates the calendar inside `parent`, using the given frame. The
    * selection starts at the current instant and the display shows its month. */
  @native def nCalendarCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  /** The selected instant, as epoch milliseconds. */
  @native def nCalendarGetSelectedDate(handle: Long): Long
  /** Moves the selection to `millis` without firing an event, and moves the
    * display to the instant's month. */
  @native def nCalendarSetSelectedDate(handle: Long, millis: Long): Unit
  /** The container (a plain NSView) has no native disabled state, so the
    * user's enabled intent is applied to every button and remembered. */
  @native def nCalendarSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nCalendarIsEnabled(handle: Long): Boolean
  /** Visibility and geometry apply to the container: it is the widget on
    * screen, so hiding or moving it hides or moves the whole grid. */
  @native def nCalendarSetVisible(handle: Long, visible: Boolean): Unit
  @native def nCalendarIsVisible(handle: Long): Boolean
  @native def nCalendarSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nCalendarGetBounds(handle: Long, out: Array[Int]): Unit
  /** Writes {year, month} — both 1-based — of the displayed month into `out`. */
  @native def nCalendarGetDisplayedMonth(handle: Long, out: Array[Int]): Unit
  /** Moves the display one month back / forward; reports nothing. */
  @native def nCalendarShowPreviousMonth(handle: Long): Unit
  @native def nCalendarShowNextMonth(handle: Long): Unit
  /**
    * Associate a date-change callback with a calendar's native handle. Passing
    * `null` removes a previous registration. Shares the date picker's
    * registration table: a calendar pick is a date change.
    */
  @native def nCalendarSetValueChangedCallback(handle: Long, callback: DateCallback): Unit
  /**
    * Pick `millis` in a calendar as if the user clicked it, so the
    * date-change path can be exercised without a mouse and a live event loop.
    * Intended for tests and examples.
    */
  @native def nSimulateCalendarSelect(handle: Long, millis: Long): Unit

  // ---- keyboard events ----
  // A keyboard component is a focusable view that reports key presses and
  // releases: an NSControl subclass whose keyDown:/keyUp: overrides fire when
  // the component has keyboard focus (it is the window's first responder and
  // the window is key). AppKit routes real key events to the first responder,
  // which does not settle headlessly, so the simulate helpers synthesise an
  // NSEvent and invoke the handler directly — probe-verified to fire
  // synchronously with no run loop and no key window. The key has no text of
  // its own (it is a focus target, not a display); the modifiers ride as the
  // osui.common.KeyModifiers bitmask, which the native layer maps onto the
  // toolkit's flags. One KeyCallback carries both directions; the fire
  // dispatcher picks the down or the up method from the event's direction.
  @native def nKeyboardCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nKeyboardSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nKeyboardIsEnabled(handle: Long): Boolean
  @native def nKeyboardSetVisible(handle: Long, visible: Boolean): Unit
  @native def nKeyboardIsVisible(handle: Long): Boolean
  @native def nKeyboardSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nKeyboardGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a key callback with a keyboard's native handle. Passing `null`
   * removes a previous registration.
   */
  @native def nKeyboardSetKeyCallback(handle: Long, callback: KeyCallback): Unit

  /**
   * Press `key` (keyCode `keyCode`, modifiers `modifiers`) as if the user
   * pressed it, routing the event through the same callback the real key press
   * reaches. For tests.
   */
  @native def nSimulateKeyDown(
      handle: Long,
      key: String,
      keyCode: Int,
      modifiers: Int
  ): Unit

  /**
   * Release `key` (keyCode `keyCode`, modifiers `modifiers`) as if the user
   * released it, routing the event through the same callback the real key
   * release reaches. For tests.
   */
  @native def nSimulateKeyUp(
      handle: Long,
      key: String,
      keyCode: Int,
      modifiers: Int
  ): Unit

  // ---- focus events ----
  // A focus component is a focusable view that reports keyboard focus gained
  // and lost: its becomeFirstResponder / resignFirstResponder overrides — the
  // real AppKit focus hooks — fire when the component takes or relinquishes
  // first-responder status. AppKit's real first-responder assignment
  // (makeFirstResponder:) does not settle headlessly, so the simulate helpers
  // invoke the hooks directly — probe-verified to fire synchronously with no
  // run loop and no key window. The component has no text of its own (it is a
  // focus target, not a display). One FocusCallback carries both directions;
  // the fire dispatcher picks the gained or the lost method.
  @native def nFocusCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nFocusSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nFocusIsEnabled(handle: Long): Boolean
  @native def nFocusSetVisible(handle: Long, visible: Boolean): Unit
  @native def nFocusIsVisible(handle: Long): Boolean
  @native def nFocusSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nFocusGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a focus callback with a focus component's native handle. Passing
   * `null` removes a previous registration.
   */
  @native def nFocusSetFocusCallback(handle: Long, callback: FocusCallback): Unit

  /**
   * Give the component focus as if the user did, routing the change through
   * the same callback the real focus gain reaches. For tests.
   */
  @native def nSimulateFocusGained(handle: Long): Unit

  /**
   * Take focus away from the component as if the user did, routing the change
   * through the same callback the real focus loss reaches. For tests.
   */
  @native def nSimulateFocusLost(handle: Long): Unit

  // ---- mouse events ----
  // A mouse component is an NSControl subclass that reports pointer gestures:
  // its mouseDown:/mouseUp:/mouseMoved:/mouseDragged: overrides fire when the
  // pointer acts on the component (no focus needed — the pointer acts on
  // whichever component is under it). AppKit routes real mouse events to the
  // view under the cursor, which does not settle headlessly, so the simulate
  // helpers synthesise an NSEvent and invoke the handler directly —
  // probe-verified to fire synchronously with no run loop and no key window.
  // The helpers take the point in the component's own coordinate space and
  // convert it onto the window for the synthesised event, so the real
  // handler's window->local conversion lands exactly on the point passed
  // (probe-verified). The button is derived from the event's TYPE, not its
  // buttonNumber (a synthesised right-mouse-down reports buttonNumber 0); the
  // coordinates ride as doubles and the modifiers as the
  // osui.common.KeyModifiers bitmask. Drag-and-drop is the pointer input's
  // other half: the component registers for the string drag type at creation
  // and reports the dropped payload's text from performDragOperation:, which
  // the simulate helper drives with a minimal NSDraggingInfo stand-in. One
  // MouseCallback carries every gesture plus the drop; the fire dispatcher
  // picks the method from the gesture kind.
  @native def nMouseCreate(parent: Long, x: Int, y: Int, w: Int, h: Int): Long
  @native def nMouseSetEnabled(handle: Long, enabled: Boolean): Unit
  @native def nMouseIsEnabled(handle: Long): Boolean
  @native def nMouseSetVisible(handle: Long, visible: Boolean): Unit
  @native def nMouseIsVisible(handle: Long): Boolean
  @native def nMouseSetBounds(handle: Long, x: Int, y: Int, w: Int, h: Int): Unit
  /** Returns {x, y, width, height} written into the supplied array. */
  @native def nMouseGetBounds(handle: Long, out: Array[Int]): Unit

  /**
   * Associate a mouse callback with a mouse component's native handle. Passing
   * `null` removes a previous registration.
   */
  @native def nMouseSetMouseCallback(handle: Long, callback: MouseCallback): Unit

  /**
   * Press the `button` (an osui.common.MouseButton jniValue) at the point
   * (`x`, `y`) in the component's own coordinate space, with `clickCount`
   * clicks and `modifiers` held, as if the user did, routing the event through
   * the same callback the real press reaches. For tests.
   */
  @native def nSimulateMousePress(
      handle: Long,
      x: Double,
      y: Double,
      button: Int,
      clickCount: Int,
      modifiers: Int
  ): Unit

  /**
   * Release the `button` (an osui.common.MouseButton jniValue) at the point
   * (`x`, `y`) in the component's own coordinate space, with `clickCount`
   * clicks and `modifiers` held, as if the user did, routing the event through
   * the same callback the real release reaches. For tests.
   */
  @native def nSimulateMouseRelease(
      handle: Long,
      x: Double,
      y: Double,
      button: Int,
      clickCount: Int,
      modifiers: Int
  ): Unit

  /**
   * Move the pointer to the point (`x`, `y`) in the component's own coordinate
   * space with `modifiers` held, as if the user did, routing the event through
   * the same callback the real move reaches. For tests.
   */
  @native def nSimulateMouseMove(
      handle: Long,
      x: Double,
      y: Double,
      modifiers: Int
  ): Unit

  /**
   * Drag the `button` (an osui.common.MouseButton jniValue) to the point
   * (`x`, `y`) in the component's own coordinate space with `modifiers` held,
   * as if the user did, routing the event through the same callback the real
   * drag reaches. For tests.
   */
  @native def nSimulateMouseDrag(
      handle: Long,
      x: Double,
      y: Double,
      button: Int,
      modifiers: Int
  ): Unit

  /**
   * Drop `data` onto the component as if the user dropped it, routing the drop
   * through the same callback the real drop reaches. For tests.
   */
  @native def nSimulateDrop(handle: Long, data: String): Unit

  /**
   * The payload a drag started on the component carries — what a drag session
   * writes onto the drag pasteboard. An empty payload (the default) means
   * drags are not sessions: mouseDragged: only reports the gesture. Setting a
   * payload makes a real drag event begin a drag session carrying it; the
   * session is gated on the event's window number, so the simulate helpers —
   * which synthesise events with window number 0 — never start one.
   */
  @native def nMouseSetDragPayload(handle: Long, payload: String): Unit

  /** The payload a drag started on the component carries; empty when it carries none. */
  @native def nMouseGetDragPayload(handle: Long): String

/** The Scala-side callback contract the native code invokes on the main thread. */
trait ActionCallback:
  /** Called on the AppKit main thread with the native handle that fired. */
  def onClick(nativeHandle: Long): Unit

/** Scala-side contract invoked when the user closes a window. */
trait WindowCloseCallback:
  def onClose(): Unit

/**
 * Scala-side contract invoked when an IDE surface is dropped on a window: the
 * window handle the drop landed on and the dropped payload's text.
 */
trait WindowDropCallback:
  def onDrop(handle: Long, data: String, x: Int, y: Int): Unit

/** Scala-side contract invoked when an IDE surface drag leaves the IDE. */
trait SurfaceDragEndCallback:
  def onDragEnded(handle: Long, payload: String): Unit

/**
 * Scala-side contract invoked when the text of a text field changes. The
 * native layer supplies both values because AppKit reports only the new text.
 */
trait TextChangeCallback:
  def onTextChanged(oldValue: String, newValue: String): Unit

/**
 * Scala-side contract invoked when a check box is toggled. Both states are
 * passed because AppKit reports only the state the control now holds.
 */
trait ToggleCallback:
  def onStateChanged(oldState: Int, newState: Int): Unit

/**
 * Scala-side contract invoked when the user changes a combo box's selection.
 * AppKit reports only the new selection, so the index is passed directly.
 */
trait SelectionCallback:
  def onSelectionChanged(selectedIndex: Int): Unit

/**
 * Scala-side contract invoked when the user activates a tree's node (a
 * double-click on it). AppKit reports only the activated node, so its index is
 * passed directly — the same index the selection contract reports.
 */
trait ActivationCallback:
  def onItemActivated(index: Int): Unit

/**
 * Scala-side contract invoked when the user changes a slider's value. Both
 * values are passed because the native layer knows the value the control held
 * before the move; a listener needs both to decide what else to do.
 */
trait ValueCallback:
  def onValueChanged(oldValue: Double, newValue: Double): Unit

/**
 * Scala-side contract invoked when the user changes a date picker's pick. Both
 * instants are passed, as epoch milliseconds, because the native layer knows
 * the instant the control held before the pick; a listener needs both to decide
 * what else to do.
 */
trait DateCallback:
  def onValueChanged(oldValue: Long, newValue: Long): Unit

/**
 * Scala-side contract invoked when the user changes a colour well's colour.
 * Each colour is passed as a 4-element array of sRGB components (red, green,
 * blue, alpha), because the native layer knows the colour the control held
 * before the change; a listener needs both to decide what else to do.
 */
trait ColorCallback:
  def onColorChanged(oldColor: Array[Double], newColor: Array[Double]): Unit

/**
 * Scala-side contract invoked when the user changes a font chooser's font. Both
 * fonts are passed — each as a family string and a point size — because the
 * native layer knows the font the control held before the change; a listener
 * needs both to decide what else to do.
 */
trait FontCallback:
  def onFontChanged(oldFamily: String, oldSize: Double, newFamily: String, newSize: Double): Unit

/**
 * Scala-side contract invoked when the user picks a file in a file chooser. The
 * path of the picked file is passed, because a listener needs to know which
 * file was chosen.
 */
trait FileCallback:
  def onFileChosen(path: String): Unit

/**
 * Scala-side contract invoked when a dialog window is dismissed. The
 * dismissal code is passed, because a listener needs to know what result the
 * dismissal reported in order to decide what else to do.
 */
trait DialogCallback:
  def onDialogDismissed(code: Int): Unit

/**
 * Scala-side contract invoked when a button in an alert / message box is
 * clicked. The clicked button's index (0-based, in the order the buttons were
 * added) is passed, because a listener needs to know which button was clicked
 * in order to decide what else to do.
 */
trait AlertCallback:
  def onAlertButton(index: Int): Unit

/**
 * Scala-side contract invoked when the user changes a rating control's rating.
 * The new rating is passed, because a listener needs to know what the rating
 * moved to in order to decide what else to do.
 */
trait RatingCallback:
  def onRatingChanged(rating: Int): Unit

/**
 * Scala-side contract invoked on each tick of a running timer. The tick fires
 * on the timer's own dispatch queue, not the UI thread — a periodic callback
 * is time-driven, and the queue that guarantees it needs no run loop.
 */
trait TickCallback:
  def onTick(): Unit

/**
 * Scala-side contract invoked when a key is pressed or released on a keyboard
 * component. The native handle that fired, the text the key produced, the
 * hardware keycode and the held modifier keys (an osui.common.KeyModifiers
 * bitmask) are passed; the native fire dispatcher calls `onKeyDown` for a
 * press and `onKeyUp` for a release, so one contract carries both directions.
 */
trait KeyCallback:
  def onKeyDown(nativeHandle: Long, key: String, keyCode: Int, modifiers: Int): Unit
  def onKeyUp(nativeHandle: Long, key: String, keyCode: Int, modifiers: Int): Unit

/**
 * Scala-side contract invoked when a component gains or loses keyboard focus.
 * The native handle that fired is passed; the native fire dispatcher calls
 * `onFocusGained` when the component takes focus and `onFocusLost` when it
 * relinquishes it, so one contract carries both directions.
 */
trait FocusCallback:
  def onFocusGained(nativeHandle: Long): Unit
  def onFocusLost(nativeHandle: Long): Unit

/**
 * Scala-side contract invoked when the pointer acts on a mouse component. The
 * native handle that fired, the point in the component's own coordinate space,
 * the button (an osui.common.MouseButton jniValue), the click count and the
 * held modifier keys (an osui.common.KeyModifiers bitmask) are passed; the
 * native fire dispatcher calls the method matching the gesture, so one
 * contract carries all four gestures — and the drop method, called by the
 * drop dispatcher, carries the dropped payload's text.
 */
trait MouseCallback:
  def onMousePress(
      nativeHandle: Long,
      x: Double,
      y: Double,
      button: Int,
      clickCount: Int,
      modifiers: Int
  ): Unit
  def onMouseRelease(
      nativeHandle: Long,
      x: Double,
      y: Double,
      button: Int,
      clickCount: Int,
      modifiers: Int
  ): Unit
  def onMouseMove(
      nativeHandle: Long,
      x: Double,
      y: Double,
      button: Int,
      clickCount: Int,
      modifiers: Int
  ): Unit
  def onMouseDrag(
      nativeHandle: Long,
      x: Double,
      y: Double,
      button: Int,
      clickCount: Int,
      modifiers: Int
  ): Unit
  def onDrop(nativeHandle: Long, data: String): Unit
