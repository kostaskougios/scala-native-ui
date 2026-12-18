package osui.ui

import osui.common.Font
import osui.common.MouseButton
import osui.common.Rgb
import osui.macos.JniBridge
import osui.macos.NativeLoader

/**
 * Entry point to the native UI subsystem. Owns the singleton JNI bridge and
 * the run-loop lifecycle.
 *
 * This object lives in the OS-neutral `osui.ui` package so that application
 * code is byte-for-byte identical on every platform: the `macos`, `windows`
 * and `linux` modules each provide `osui.ui.*` implementations, and exactly
 * one of them is on the classpath.
 *
 * Threading model
 * ---------------
 * Native toolkits generally require UI objects to be created and used from the
 * main thread, and the event loop may only be entered there too. On macOS this
 * means the *process* main thread, which is not the JVM's `main` thread; the
 * native module therefore marshals every AppKit call onto GCD's main queue and
 * pumps the event loop on the main queue.
 *
 * Two flavours of bootstrap are provided:
 *   - [[runApp]]            — builds the UI and returns (used by tests)
 *   - [[runAppInteractive]]  — builds the UI and then pumps the event loop
 *     until [[requestStop]] is called (used by the examples)
 */
object Ui:
  /** Lazily-created JNI facade. */
  lazy val nativeBridge: JniBridge =
    NativeLoader.ensureLoaded()
    new JniBridge

  /** Create the shared application object. Must be called before any UI work. */
  def start(): Long = nativeBridge.nAppStart()

  /** Block the current thread running the native event loop. */
  def runLoop(): Unit = nativeBridge.nRunLoop()

  /** Stop the native event loop (causes [[runLoop]] to return). */
  def stop(): Unit = nativeBridge.nAppStop()

  /**
    * Set the application icon from the encoded image bytes (e.g. PNG). AppKit
    * keeps the image in the dock tile, the window icon and the menu bar, so
    * this is the one place the app's identity is set. An empty array clears
    * the icon.
    */
  def setAppIcon(bytes: Array[Byte]): Unit = nativeBridge.nAppSetIcon(bytes)

  /**
   * Fire a click on the given button on the native UI thread. Intended for
   * tests and examples that exercise the action-event path without a physical
   * mouse click.
   */
  def simulateClick(button: Button): Unit =
    nativeBridge.nSimulateClick(button.nativeHandle)

  /**
   * Replace a text field's contents on the native UI thread and report it as a
   * user edit, so the text-change path can be exercised without a keyboard and
   * a live event loop. Intended for tests and examples.
   */
  def simulateTextFieldEdit(field: TextField, value: String): Unit =
    nativeBridge.nSimulateTextFieldEdit(field.nativeHandle, value)

  /**
   * Replace a password field's contents on the native UI thread and report it
   * as a user edit, so the text-change path can be exercised without a
   * keyboard and a live event loop. Intended for tests and examples.
   */
  def simulatePasswordFieldEdit(field: PasswordField, value: String): Unit =
    nativeBridge.nSimulatePasswordFieldEdit(field.nativeHandle, value)

  /**
   * Replace a text area's contents on the native UI thread and report it as a
   * user edit, so the text-change path can be exercised without a keyboard and
   * a live event loop. Intended for tests and examples.
   */
  def simulateTextAreaEdit(area: TextArea, value: String): Unit =
    nativeBridge.nSimulateTextAreaEdit(area.nativeHandle, value)

  /**
   * Insert text into a text area through AppKit's real editing entry point
   * (`insertText:`), driving the `NSTextViewDelegate` hook rather than
   * bypassing it. Intended for tests and examples that must exercise the real
   * typing path.
   */
  def simulateTextAreaType(area: TextArea, value: String): Unit =
    nativeBridge.nSimulateTextAreaType(area.nativeHandle, value)

  /**
   * Toggle a check box on the native UI thread and report it as a user click,
   * so the toggle path can be exercised without a mouse and a live event loop.
   * Intended for tests and examples.
   */
  def simulateToggle(box: CheckBox): Unit =
    nativeBridge.nSimulateToggle(box.nativeHandle)

  /**
   * Click a radio button through AppKit's real click path, so the group's
   * exclusivity and the callback dispatch are exercised without a mouse and
   * a live event loop. Intended for tests and examples.
   */
  def simulateRadioClick(radio: RadioButton): Unit =
    nativeBridge.nSimulateRadioClick(radio.nativeHandle)

  /**
   * Fire a plain menu item's activation as if the user clicked it, routing the
   * click through the same callback the real click reaches. Intended for tests
   * and examples.
   */
  def simulateMenuItemClick(item: MenuItem): Unit =
    nativeBridge.nSimulateClick(item.nativeHandle)

  /**
   * Activate a toolbar item as if the user clicked it, routing the click
   * through the same callback the real click reaches. Intended for tests and
   * examples.
   */
  def simulateToolbarItemClick(item: ToolbarItem): Unit =
    nativeBridge.nSimulateClick(item.nativeHandle)

  /**
   * Toggle a check menu item as if the user clicked it, so the toggle path can
   * be exercised without a mouse and a live event loop. Intended for tests and
   * examples.
   */
  def simulateMenuToggle(item: CheckMenuItem): Unit =
    nativeBridge.nSimulateMenuToggle(item.nativeHandle)

  /**
   * Select a radio menu item through the same dispatch the real click reaches,
   * so the group's exclusivity and the callback dispatch are exercised without
   * a mouse and a live event loop. Intended for tests and examples.
   */
  def simulateMenuSelect(item: RadioMenuItem): Unit =
    nativeBridge.nSimulateMenuSelect(item.nativeHandle)

  /**
   * Select an item in a combo box as if the user picked it from the drop-down,
   * so the selection-change path can be exercised without a mouse and a live
   * event loop. Intended for tests and examples.
   */
  def simulateComboBoxSelect(combo: ComboBox, index: Int): Unit =
    nativeBridge.nSimulateComboBoxSelect(combo.nativeHandle, index)

  /**
   * Select an item in a list box as if the user picked it from the list, so
   * the selection-change path can be exercised without a mouse and a live
   * event loop. Intended for tests and examples.
   */
  def simulateListBoxSelect(list: ListBox, index: Int): Unit =
    nativeBridge.nSimulateListBoxSelect(list.nativeHandle, index)

  /**
   * Select a tab in a tab strip as if the user picked it from the strip, so
   * the selection-change path can be exercised without a mouse and a live
   * event loop. Intended for tests and examples.
   */
  def simulateTabStripSelect(strip: TabStrip, index: Int): Unit =
    nativeBridge.nSimulateTabStripSelect(strip.nativeHandle, index)

  /** Close a tab as if the user clicked its close icon, for tests and examples. */
  def simulateTabStripClose(strip: TabStrip, index: Int): Unit =
    nativeBridge.nSimulateTabStripClose(strip.nativeHandle, index)

  /**
    * Select a row in a table as if the user picked it from the grid, so the
    * selection-change path can be exercised without a mouse and a live event
    * loop. Intended for tests and examples.
    */
  def simulateTableSelect(table: Table, index: Int): Unit =
    nativeBridge.nSimulateTableSelect(table.nativeHandle, index)

  /**
    * Select a node in a tree as if the user picked it from the tree, so the
    * selection-change path can be exercised without a mouse and a live event
    * loop. Intended for tests and examples.
    */
  def simulateTreeSelect(tree: Tree, index: Int): Unit =
    nativeBridge.nSimulateTreeSelect(tree.nativeHandle, index)

  /**
    * Activate a node in a tree as if the user double-clicked it, so the
    * activation path can be exercised without a mouse and a live event loop.
    * The double-click also selects the node, so a selection event may fire
    * alongside. Intended for tests and examples.
    */
  def simulateTreeActivate(tree: Tree, index: Int): Unit =
    nativeBridge.nSimulateTreeActivate(tree.nativeHandle, index)

  /**
    * Select a node in a browser as if the user picked it from the browser, so
    * the selection-change path can be exercised without a mouse and a live
    * event loop. Intended for tests and examples.
    */
  def simulateBrowserSelect(browser: Browser, index: Int): Unit =
    nativeBridge.nSimulateBrowserSelect(browser.nativeHandle, index)

  /**
    * Click an image view as if the user clicked it, so the click path can be
    * exercised without a mouse and a live event loop. Intended for tests and
    * examples.
    */
  def simulateImageClick(imageView: ImageView): Unit =
    nativeBridge.nSimulateClick(imageView.nativeHandle)

  /**
    * Force one synchronous paint of a canvas and return the cumulative paint
    * count, so the drawing path can be exercised without a run loop — AppKit's
    * deferred display never runs without one (probe-verified). Intended for
    * tests and examples.
    */
  def forceCanvasRender(canvas: Canvas): Int =
    nativeBridge.nCanvasForceRender(canvas.nativeHandle)

  /**
   * Move a slider's knob to `value` as if the user dragged it there, so the
   * value-change path can be exercised without a mouse and a live event loop.
   * Intended for tests and examples.
   */
  def simulateSliderChange(slider: Slider, value: Double): Unit =
    nativeBridge.nSimulateSliderChange(slider.nativeHandle, value)

  /**
   * Step a spin box's value to `value` as if the user stepped it there, so the
   * value-change path can be exercised without a mouse and a live event loop.
   * Intended for tests and examples.
   */
  def simulateSpinBoxChange(spin: SpinBox, value: Double): Unit =
    nativeBridge.nSimulateSpinBoxChange(spin.nativeHandle, value)

  /**
   * Pick `millis` in a date picker as if the user chose it, so the
   * date-change path can be exercised without a mouse and a live event loop.
   * Intended for tests and examples.
   */
  def simulateDatePickerChange(picker: DatePicker, millis: Long): Unit =
    nativeBridge.nSimulateDatePickerChange(picker.nativeHandle, millis)

  /**
   * Pick `millis` in a calendar as if the user clicked it, so the
   * date-change path can be exercised without a mouse and a live event loop.
   * Intended for tests and examples.
   */
  def simulateCalendarSelect(calendar: Calendar, millis: Long): Unit =
    nativeBridge.nSimulateCalendarSelect(calendar.nativeHandle, millis)

  /**
   * Change a colour well's colour as if the user picked it, so the
   * colour-change path can be exercised without a mouse and a live event loop.
   * Intended for tests and examples.
   */
  def simulateColorWellChange(well: ColorWell, color: Rgb): Unit =
    nativeBridge.nSimulateColorWellChange(
      well.nativeHandle, color.red, color.green, color.blue, color.alpha
    )

  /**
   * Change a font chooser's font as if the user picked it, so the font-change
   * path can be exercised without a mouse and a live event loop. Intended for
   * tests and examples.
   */
  def simulateFontChooserChange(chooser: FontChooser, font: Font): Unit =
    nativeBridge.nSimulateFontChooserChange(
      chooser.nativeHandle, font.family, font.size
    )

  /**
   * Pick `path` in a file chooser as if the user chose it, so the file-chosen
   * path can be exercised without a mouse and a live event loop. Intended for
   * tests and examples.
   */
  def simulateFileChooserChange(chooser: FileChooser, path: String): Unit =
    nativeBridge.nSimulateFileChooserChange(chooser.nativeHandle, path)

  /**
   * Pick `path` in a folder chooser as if the user chose it, so the file-chosen
   * path can be exercised without a mouse and a live event loop. A folder
   * chooser shares the file chooser's native path; only its panel differs.
   * Intended for tests and examples.
   */
  def simulateFolderChooserChange(chooser: FolderChooser, path: String): Unit =
    nativeBridge.nSimulateFileChooserChange(chooser.nativeHandle, path)

  /**
   * Pick `path` in a save chooser as if the user chose it, so the file-chosen
   * path can be exercised without a modal session and a live event loop. A save
   * chooser shares the file chooser's native path; only its panel differs.
   * Intended for tests and examples that must exercise the pick path.
   */
  def simulateSaveChooserChange(chooser: SaveChooser, path: String): Unit =
    nativeBridge.nSimulateFileChooserChange(chooser.nativeHandle, path)

  /**
   * Dismiss a dialog with `code` as if it had been dismissed, so the dismiss
   * path can be exercised without a modal session and a live event loop.
   * Intended for tests and examples.
   */
  def simulateDialogDismiss(dialog: Dialog, code: Int): Unit =
    nativeBridge.nSimulateDialogDismiss(dialog.nativeHandle, code)

  /**
   * Click a button in an alert as if the user clicked it, so the button-click
   * path can be exercised without a modal session and a live event loop.
   * Intended for tests and examples.
   */
  def simulateAlertButton(alert: Alert, index: Int): Unit =
    nativeBridge.nSimulateAlertButton(alert.nativeHandle, index)

  /**
   * Toggle a switch button as if the user clicked it, so the toggle path can be
   * exercised without a mouse and a live event loop. Intended for tests and
   * examples.
   */
  def simulateSwitchButtonToggle(sw: SwitchButton): Unit =
    nativeBridge.nSimulateSwitchButtonToggle(sw.nativeHandle)

  /**
   * Select a segment in a segmented control as if the user picked it, so the
   * selection-change path can be exercised without a mouse and a live event
   * loop. Intended for tests and examples.
   */
  def simulateSegmentedControlSelect(control: SegmentedControl, index: Int): Unit =
    nativeBridge.nSimulateSegmentedControlSelect(control.nativeHandle, index)

  /**
   * Rate `rating` stars in a rating control as if the user clicked that star,
   * so the rating-change path can be exercised without a mouse and a live
   * event loop. Intended for tests and examples.
   */
  def simulateRatingChange(control: RatingControl, rating: Int): Unit =
    nativeBridge.nSimulateRatingControlChange(control.nativeHandle, rating)

  /**
   * Replace a search field's contents and report it as a user edit, so the
   * text-change path can be exercised without a keyboard and a live event
   * loop. Intended for tests and examples.
   */
  def simulateSearchFieldEdit(field: SearchField, value: String): Unit =
    nativeBridge.nSimulateSearchFieldEdit(field.nativeHandle, value)

  /**
   * Submit a search field as if the user pressed Return, so the search path
   * can be exercised without a keyboard and a live event loop. Intended for
   * tests and examples.
   */
  def simulateSearchFieldSearch(field: SearchField): Unit =
    nativeBridge.nSimulateSearchFieldSearch(field.nativeHandle)

  /**
   * Toggle a section as if the user clicked its disclosure header, so the
   * expand / collapse path can be exercised without a mouse and a live event
   * loop. Intended for tests and examples.
   */
  def simulateSectionToggle(section: Section): Unit =
    nativeBridge.nSimulateSectionToggle(section.nativeHandle)

  /**
   * Press a key on a keyboard as if the user pressed it, so the key-down path
   * can be exercised without a physical keyboard and a live event loop.
   * Intended for tests and examples.
   */
  def simulateKeyDown(keyboard: Keyboard, key: String, keyCode: Int, modifiers: Int): Unit =
    nativeBridge.nSimulateKeyDown(keyboard.nativeHandle, key, keyCode, modifiers)

  /**
   * Release a key on a keyboard as if the user released it, so the key-up path
   * can be exercised without a physical keyboard and a live event loop.
   * Intended for tests and examples.
   */
  def simulateKeyUp(keyboard: Keyboard, key: String, keyCode: Int, modifiers: Int): Unit =
    nativeBridge.nSimulateKeyUp(keyboard.nativeHandle, key, keyCode, modifiers)

  /**
   * Press a key on a text area as if the user pressed it, so the area's
   * key-down path can be exercised without a physical keyboard and a live
   * event loop. Intended for tests and examples.
   */
  def simulateTextAreaKeyDown(
      area: TextArea,
      key: String,
      keyCode: Int,
      modifiers: Int
  ): Unit =
    nativeBridge.nSimulateTextAreaKeyDown(area.nativeHandle, key, keyCode, modifiers)

  /**
   * Release a key on a text area as if the user released it, so the area's
   * key-up path can be exercised without a physical keyboard and a live event
   * loop. Intended for tests and examples.
   */
  def simulateTextAreaKeyUp(
      area: TextArea,
      key: String,
      keyCode: Int,
      modifiers: Int
  ): Unit =
    nativeBridge.nSimulateTextAreaKeyUp(area.nativeHandle, key, keyCode, modifiers)

  /**
   * Give a focus component focus as if the user did, so the focus-gained path
   * can be exercised without a live event loop. Intended for tests and
   * examples.
   */
  def simulateFocusGained(focus: Focus): Unit =
    nativeBridge.nSimulateFocusGained(focus.nativeHandle)

  /**
   * Take focus away from a focus component as if the user did, so the
   * focus-lost path can be exercised without a live event loop. Intended for
   * tests and examples.
   */
  def simulateFocusLost(focus: Focus): Unit =
    nativeBridge.nSimulateFocusLost(focus.nativeHandle)

  /**
   * Press a mouse button as if the user pressed it, so the press path can be
   * exercised without a physical mouse and a live event loop. The point is in
   * the mouse's own coordinate space — what the event reports — and `button`
   * is the button the gesture uses. Intended for tests and examples.
   */
  def simulateMousePress(
      mouse: Mouse,
      x: Double,
      y: Double,
      button: MouseButton,
      clickCount: Int,
      modifiers: Int
  ): Unit =
    nativeBridge.nSimulateMousePress(
      mouse.nativeHandle, x, y, button.jniValue, clickCount, modifiers
    )

  /**
   * Release a mouse button as if the user released it, so the release path can
   * be exercised without a physical mouse and a live event loop. The point is
   * in the mouse's own coordinate space. Intended for tests and examples.
   */
  def simulateMouseRelease(
      mouse: Mouse,
      x: Double,
      y: Double,
      button: MouseButton,
      clickCount: Int,
      modifiers: Int
  ): Unit =
    nativeBridge.nSimulateMouseRelease(
      mouse.nativeHandle, x, y, button.jniValue, clickCount, modifiers
    )

  /**
   * Move the pointer as if the user moved it, so the move path can be
   * exercised without a physical mouse and a live event loop. The point is in
   * the mouse's own coordinate space. Intended for tests and examples.
   */
  def simulateMouseMove(mouse: Mouse, x: Double, y: Double, modifiers: Int): Unit =
    nativeBridge.nSimulateMouseMove(mouse.nativeHandle, x, y, modifiers)

  /**
   * Drag a mouse button as if the user dragged it (the pointer moves with the
   * button held), so the drag path can be exercised without a physical mouse
   * and a live event loop. The point is in the mouse's own coordinate space.
   * Intended for tests and examples.
   */
  def simulateMouseDrag(
      mouse: Mouse,
      x: Double,
      y: Double,
      button: MouseButton,
      modifiers: Int
  ): Unit =
    nativeBridge.nSimulateMouseDrag(mouse.nativeHandle, x, y, button.jniValue, modifiers)

  /**
   * Drop `data` onto a mouse as if the user dropped it, so the drag-and-drop
   * path can be exercised without a real drag and a live event loop.
   * Intended for tests and examples.
   */
  def simulateDrop(mouse: Mouse, data: String): Unit =
    nativeBridge.nSimulateDrop(mouse.nativeHandle, data)

  /**
   * Drop `data` onto a window as if the user dropped a panel drag on it, so
   * the window-drop path can be exercised without a real drag and a live
   * event loop. Intended for tests and examples.
   */
  def simulateWindowDrop(window: Window, data: String): Unit =
    val bounds = window.bounds
    simulateWindowDrop(window, data, bounds.width / 2, bounds.height / 2)

  /** Simulate a drop at a content-area point, in window-local coordinates. */
  def simulateWindowDrop(window: Window, data: String, x: Int, y: Int): Unit =
    nativeBridge.nSimulateWindowDrop(window.nativeHandle, data, x, y)

  /**
   * Run `body` inside a bootstrapped native session. `body` builds the UI and
   * returns immediately; suitable for tests where no event pumping is needed.
   */
  def runApp(body: => Unit): Unit =
    start()
    try
      body
    finally
      stop()

  /**
   * Interactive bootstrap: starts the native toolkit, builds the UI in `body`,
   * then pumps the event loop on the current thread until [[requestStop]] is
   * called — typically from an event listener such as a window-close handler.
   *
   * {{{
   * Ui.runAppInteractive:
   *   val win = Window.create("Demo", 320, 200)
   *   val btn = Button.create("Click", win)
   *   btn.onAction(_ => println("clicked"))
   *   win.onClose(() => Ui.requestStop())
   *   win.open()
   * }}}
   */
  def runAppInteractive(body: => Unit): Unit =
    start()
    try
      body
      runLoop()
    finally stop()

  /** Ask [[runLoop]] to return; safe to call from any event listener. */
  def requestStop(): Unit = stop()