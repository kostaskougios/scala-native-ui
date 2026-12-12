package osui.common

/**
 * A component that can release the native resources it holds.
 *
 * `dispose()` releases the component's native handle and every resource tied
 * to it: callback registrations are removed (no more events fire), a timer is
 * cancelled, a window is untracked and released, and a view is removed from
 * its parent and released. After disposal the component is inert: every method
 * is a no-op and [[isDisposed]] is `true`. Disposing an already-disposed
 * component is a no-op.
 */
trait UiDisposable:
  /** Release the native resources held by this component. */
  def dispose(): Unit

  /** Whether this component has been disposed. */
  def isDisposed: Boolean

/**
 * The root of the widget hierarchy. Every OS-specific widget implements this
 * trait. Implementations live in the per-OS modules and call into native code
 * via JNI.
 */
trait UiComponent extends UiDisposable:
  /** Stable identifier for this component, used to route native events. */
  def id: Long

  /** Human readable label/title. */
  def text: String
  def text_=(s: String): Unit

  /** Whether the component accepts user input. */
  def isEnabled: Boolean
  def setEnabled(enabled: Boolean): Unit

  /** Whether the component is drawn. */
  def isVisible: Boolean
  def setVisible(visible: Boolean): Unit

  /** Outer bounds within the parent. */
  def bounds: Rectangle
  def setBounds(r: Rectangle): Unit

  /**
   * The accessibility label announced to assistive technologies (a screen
   * reader, VoiceOver, …) in place of, or alongside, [[text]]. The empty
   * string means "no label has been set", so the assistive technology falls
   * back to whatever the widget already exposes. Writing a label replaces it.
   *
   * Like every other property here this is a plain hook: a write is a plain
   * set and fires no event of its own.
   */
  def accessibilityLabel: String
  def accessibilityLabel_=(s: String): Unit

  /**
   * The accessibility role — what kind of thing the widget is, as an opaque
   * role string (on macOS an Accessibility role such as `"AXButton"` or
   * `"AXStaticText"`). A freshly created widget reports `"AXUnknown"` until a
   * role is set; writing a role replaces it. The role is carried as the plain
   * string the OS reports so it round-trips exactly on every platform.
   */
  def accessibilityRole: String
  def accessibilityRole_=(s: String): Unit

  /**
   * The context menu that pops up when the user right-clicks (control-clicks)
   * this widget. `None` — the default — means no menu is attached, so a
   * right-click does nothing out of the ordinary; writing a menu attaches it,
   * and writing `None` detaches it again.
   *
   * The menu itself is a [[UiContextMenu]]: it carries the same items API a
   * menu-bar [[UiMenu]] offers, plus [[UiContextMenu.popUp]] to show it on
   * demand. Right-clicking a widget that carries one pops it up.
   */
  def contextMenu: Option[UiContextMenu]
  def contextMenu_=(menu: Option[UiContextMenu]): Unit

  /**
   * The OS-native handle of this component. It is used to route native events
   * back to the right widget and to parent child widgets into a container. It
   * is an implementation detail of the OS module (a native pointer), so it is
   * deliberately not part of the public API — only the OS modules and the
   * widget factories that parent children into a container read it.
   */
  private[osui] def nativeHandle: Long

/** A component that can hold child components. */
trait UiContainer extends UiComponent:
  def children: Seq[UiComponent]
  def add(child: UiComponent): Unit
  def remove(child: UiComponent): Unit

/**
 * A container widget that groups other widgets — an `NSBox` on macOS, a
 * container panel on Windows, a `GtkBox`/`GtkFrame` on Linux.
 *
 * A panel is the generic container: it is itself placed inside a window (or
 * another container) and holds child widgets, which are parented into it the
 * same way they are parented into a [[UiWindow]]. It fires no events of its
 * own — it is the surface other widgets are laid out on.
 */
trait UiPanel extends UiContainer

/**
 * A group box — a [[UiPanel]] whose border carries a [[title]] — an `NSBox`
 * with a title on macOS, a `BS_GROUPBOX` control on Windows, a `GtkFrame` with
 * a label on Linux.
 *
 * A group box is a panel in all but appearance: the same children, the same
 * parenting, the same enabled/visibility/bounds. Its only addition is the
 * [[title]] drawn on its border, which labels the group.
 */
trait UiGroupBox extends UiPanel:
  /** The title drawn on the group box's border. */
  def title: String
  def title_=(s: String): Unit

/**
 * A stack / card layout — an `NSStackView` on macOS, a card panel on Windows,
 * a `GtkStack` on Linux.
 *
 * A stack is a container that shows exactly one of its children — a *card* — at
 * a time. Every child added to the stack is a card; [[selectedIndex]] picks
 * which one is shown, and the others are hidden. Cards are parented into the
 * stack the same way they are parented into a [[UiWindow]] or a [[UiPanel]].
 *
 * As with every stateful widget here, a programmatic write ([[selectedIndex_=`]])
 * is silent: the stack fires no events of its own — switching a card is a
 * layout action, not a user gesture the stack reports. An out-of-range index is
 * ignored, and a freshly created stack shows no card ([[selectedIndex]] is -1)
 * until one is selected.
 */
trait UiStack extends UiContainer:
  /**
   * The index of the card currently shown, or -1 when no card is shown. Writing
   * an out-of-range index is ignored.
   */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The card currently shown, if any. */
  def selected: Option[UiComponent] =
    val i = selectedIndex
    val cards = children
    if i >= 0 && i < cards.size then Some(cards(i)) else None

/**
 * A flow layout container — a `GtkFlowBox`-style surface on Linux, a manually
 * laid-out view on macOS, a flow panel on Windows.
 *
 * A flow lays its children out in rows: each child is placed after the previous
 * one, and a child that no longer fits the container's width starts a new row
 * beneath it. Every child keeps its own size — the container only positions the
 * children, it never resizes them. [[spacing]] is the gap left between two
 * neighbours, on both axes.
 *
 * Like the other containers here a flow fires no events of its own — laying
 * children out is a layout action, not a user gesture the container reports —
 * and a programmatic write ([[spacing_=`]]) is silent. Re-laying out happens
 * whenever a child is added or removed, the container is resized, or [[spacing_=`]]
 * changes.
 */
trait UiFlow extends UiContainer:
  /**
   * The gap (in points) left between two flowed children, on both axes:
   * horizontally between children on a row and vertically between rows. `0`
   * (the default) packs the children tight.
   */
  def spacing: Int
  def spacing_=(n: Int): Unit

/**
 * A grid layout container — a `GtkGrid`-style surface on Linux, a manually
 * laid-out view on macOS, a grid panel on Windows.
 *
 * A grid arranges its children in a fixed number of [[columns]], row by row:
 * the first [[columns]] children fill the first row, the next [[columns]] the
 * second, and so on. The cells are uniform — each is as large as the largest
 * child — and every child keeps its own size, placed at the top-left of its
 * cell; the container only positions the children, it never resizes them.
 * [[spacing]] is the gap left between two cells, on both axes.
 *
 * Like the other containers here a grid fires no events of its own — laying
 * children out is a layout action, not a user gesture the container reports —
 * and a programmatic write ([[columns_=`]] / [[spacing_=`]]) is silent.
 * Re-laying out happens whenever a child is added or removed, the container is
 * resized, or [[columns_=`]] / [[spacing_=`]] change.
 */
trait UiGrid extends UiContainer:
  /**
   * The number of columns children are arranged into. A write outside
   * `1..maxValue` is clamped to at least `1` — a grid with no columns has
   * nowhere to put a child.
   */
  def columns: Int
  def columns_=(n: Int): Unit

  /**
   * The gap (in points) left between two grid cells, on both axes:
   * horizontally between cells in a row and vertically between rows. `0`
   * (the default) packs the cells tight.
   */
  def spacing: Int
  def spacing_=(n: Int): Unit

/**
 * The region of a [[UiBorder]] container that a child is placed into.
 *
 * Each case carries a stable integer code so the value can cross the JNI
 * boundary without every OS module having to map its own native constants.
 */
enum BorderRegion(val jniValue: Int):
  /** The top edge: spans the full width at the child's own height. */
  case North extends BorderRegion(0)
  /** The bottom edge: spans the full width at the child's own height. */
  case South extends BorderRegion(1)
  /** The right edge: the child's own width, at the band's full height. */
  case East extends BorderRegion(2)
  /** The left edge: the child's own width, at the band's full height. */
  case West extends BorderRegion(3)
  /** The middle: fills whatever space the other regions leave over. */
  case Center extends BorderRegion(4)

object BorderRegion:
  /** Decode a JNI integer back into a [[BorderRegion]]; unknown codes -> [[Center]]. */
  def fromJni(code: Int): BorderRegion = code match
    case 0 => North
    case 1 => South
    case 2 => East
    case 3 => West
    case _ => Center

/**
 * A border layout container — a manually laid-out view on macOS, a border panel
 * on Windows, a `GtkBox`-composed border on Linux.
 *
 * A border places its children into five named regions around the edges of the
 * container: [[BorderRegion.North]] (the top edge), [[BorderRegion.South]] (the
 * bottom edge), [[BorderRegion.East]] (the right edge), [[BorderRegion.West]]
 * (the left edge) and [[BorderRegion.Center]] (the middle). Each region holds
 * at most one child: adding a child to a region that already holds one removes
 * the child already there.
 *
 * The regions size themselves around the children they hold — north and south
 * span the full width at the child's own height, east and west take the child's
 * own width at the full height of the band left between north and south, and
 * centre fills whatever is left over. [[spacing]] is the gap left between two
 * adjacent regions, on both axes.
 *
 * Unlike the flow and grid containers — which only position their children and
 * never resize them — a border *sizes* its children to the region they occupy:
 * that is the point of a border layout. A child's own size (the bounds it was
 * given when it was added) is the size its region is built around.
 *
 * Like the other containers here a border fires no events of its own — laying
 * children out is a layout action, not a user gesture the container reports —
 * and a programmatic write ([[spacing_=`]]) is silent. Re-laying out happens
 * whenever a child is added or removed, the container is resized, or
 * [[spacing_=`]] changes.
 */
trait UiBorder extends UiContainer:
  /**
   * The gap (in points) left between two adjacent regions, on both axes:
   * vertically between north and the middle band and between the middle band
   * and south, and horizontally between west / east and the centre column. `0`
   * (the default) packs the regions tight.
   */
  def spacing: Int
  def spacing_=(n: Int): Unit

  /**
   * Adopt `child` into `region`, re-laying the container out. A region holds at
   * most one child: adding a child to a region that already holds one removes
   * the child already there. Adopting a child that is already this container's
   * child — in another region — moves it.
   */
  def add(child: UiComponent, region: BorderRegion): Unit

  /** The region `child` occupies, if `child` is this container's child. */
  def regionOf(child: UiComponent): Option[BorderRegion]

  /** The regionless [[UiContainer.add]] places a child into the centre. */
  override def add(child: UiComponent): Unit = add(child, BorderRegion.Center)

/**
 * A scrollable content container — an `NSScrollView` on macOS, a scrolled
 * panel on Windows, a `GtkScrolledWindow` on Linux.
 *
 * A scroller is a container whose content scrolls when it outgrows the visible
 * area. The content is adopted as the scroll view's document view: the scroll
 * view shows as much of the content as fits and provides scrollers for the
 * rest. A scroller holds at most one piece of content — adding a child to a
 * scroller that already holds one removes the child already there — and the
 * content keeps its own size, which is the size of the scrollable area.
 *
 * Like the other containers here a scroller fires no events of its own —
 * scrolling is a view action, not a user gesture the scroller reports — and
 * [[UiComponent.text]] is always the empty string, because a scroller carries
 * no label of its own.
 */
trait UiScroller extends UiContainer:
  /** The content the scroller scrolls, if it holds any. */
  def content: Option[UiComponent] = children.headOption

/**
 * A collapsible / disclosure section — an `NSView` carrying a disclosure
 * header on macOS, an expander on Windows, a `GtkExpander` on Linux.
 *
 * A section is a container whose children are shown when the section is
 * expanded and hidden when it is collapsed. Its header carries a disclosure
 * triangle and the section's [[UiComponent.text]]; clicking the header flips
 * the expanded state and fires [[onStateChanged]]. A section holds any number
 * of children and adopts them the same way the [[UiStack]] and [[UiBorder]]
 * do — a child created in one container can be moved into a section.
 *
 * The expanded state is the section's only state, and it is a plain on/off:
 * expanded (the children shown) maps to [[CheckState.On]] and collapsed (the
 * children hidden) to [[CheckState.Off]], so the section reports through the
 * same [[ToggleEvent]] the check box, switch and radio use. A freshly created
 * section is expanded.
 *
 * As with every stateful widget here, a programmatic write ([[setExpanded]])
 * is silent: only a user-driven header click reports an event.
 */
trait UiSection extends UiContainer:
  /**
   * Whether the section's children are shown. Writing it hides or shows them
   * without firing an event — only a user-driven header click reports one.
   */
  def isExpanded: Boolean
  def setExpanded(expanded: Boolean): Unit

  /**
   * Register a listener fired when the user expands or collapses the section,
   * carrying both the state that preceded the change and the new one (expanded
   * is [[CheckState.On]], collapsed [[CheckState.Off]]). Returns a
   * de-registration token.
   */
  def onStateChanged(listener: ToggleEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offStateChanged(sub: Subscription): Unit

/**
 * The orientation of a [[UiSplitPane]] — the way its panes are arranged.
 *
 * Each case carries a stable integer code so the value can cross the JNI
 * boundary without every OS module having to map its own native constants.
 */
enum SplitOrientation(val jniValue: Int):
  /** The panes sit side by side and the divider runs vertically. */
  case Horizontal extends SplitOrientation(0)
  /** The panes are stacked and the divider runs horizontally. */
  case Vertical extends SplitOrientation(1)

/**
 * A split pane — an `NSSplitView` on macOS, a splitter window on Windows, a
 * `GtkPaned` on Linux.
 *
 * A split pane is a container that divides its area into panes separated by a
 * divider the user can drag. Every child added to the split pane is a pane;
 * panes are parented in the same way they are parented into a [[UiWindow]] or
 * a [[UiPanel]]. Adding or removing a pane re-tiles the panes: they, plus the
 * dividers between them, fill the split pane again.
 *
 * [[dividerPosition]] is the position of the split pane's first divider — the
 * distance in points from the leading edge: from the left edge when
 * [[SplitOrientation.Horizontal]], from the top edge when
 * [[SplitOrientation.Vertical]]. A split pane holding fewer than two panes has
 * no divider: the position reads as `0` and writing it is ignored. A position
 * the panes cannot honour is clamped, exactly as dragging the divider there
 * would be.
 *
 * The orientation is fixed at creation. Like the other containers here a split
 * pane fires no events of its own — tiling the panes and dragging a divider are
 * layout actions, not gestures the container reports — and a programmatic
 * write ([[dividerPosition_=`]]) is silent.
 */
trait UiSplitPane extends UiContainer:
  /** The way the split pane's panes are arranged; fixed at creation. */
  def orientation: SplitOrientation

  /**
   * The position of the split pane's first divider, from the leading edge: the
   * left edge when [[SplitOrientation.Horizontal]], the top edge when
   * [[SplitOrientation.Vertical]]. Reads as `0` when the split pane holds
   * fewer than two panes — there is no divider — and writing it is then
   * ignored.
   */
  def dividerPosition: Int
  def dividerPosition_=(position: Int): Unit

/** A top-level window. */
trait UiWindow extends UiContainer:
  def title: String
  def title_=(s: String): Unit

  /** Show the window, centred and made key/frontmost if possible. */
  def open(): Unit

  /** Bring the window forward without necessarily making it key. */
  def show(): Unit

  /** Hide the window without destroying it, so [[show]] can bring it back. */
  def hide(): Unit

  /** Whether the window is currently on screen. */
  def isVisible: Boolean

  /** Close and release the window. */
  def close(): Unit

  /**
   * The window's frame in screen coordinates. The origin convention belongs to
   * the toolkit (AppKit's origin is the bottom-left), so treat this as an
   * opaque round-trip of [[setBounds]] rather than portable screen maths.
   */
  def bounds: Rectangle

  /** Move and resize the window. */
  def setBounds(r: Rectangle): Unit

  /** Minimise the window (into the Dock on macOS, the taskbar elsewhere). */
  def minimize(): Unit

  /** Restore a minimised window. */
  def deminimize(): Unit

  /** Whether the window is currently minimised. */
  def isMinimized: Boolean

  /** Toggle maximised state, as the window's zoom button would. */
  def maximize(): Unit

  /** Whether the window is currently maximised. */
  def isMaximized: Boolean

  /** Bring the window above every other window. */
  def raise(): Unit

  /** Send the window below every other window. */
  def lower(): Unit

  /** Activate the application and make this window the key (focused) window. */
  def activate(): Unit

  /** Whether this window is the application's key window. */
  def isActive: Boolean

  /** Whether the window may take keyboard focus at all. */
  def isFocusable: Boolean
  def setFocusable(focusable: Boolean): Unit

  /**
   * Register a listener fired when the user closes the window (by clicking the
   * close button, pressing the platform's close shortcut, or calling
   * [[close]]). Examples use this to know when to stop the event loop.
   */
  def onClose(listener: () => Unit): Subscription

  /** Remove a previously registered close listener. */
  def offClose(sub: Subscription): Unit

/**
 * A dialog window — a top-level window shown either modelessly ([[open]]) or
 * modally ([[exec]]), and dismissed with a result code.
 *
 * A dialog is the interactive counterpart of an [[UiAlert]]: where an alert is
 * a fixed message with buttons, a dialog is a window the application fills and
 * dismisses itself. It can be shown two ways:
 *   - [[open]] shows it *modelessly* — it appears and the caller keeps going;
 *   - [[exec]] shows it *modally* — it blocks the calling thread until the
 *     dialog is dismissed, then returns the result code.
 *
 * A dialog is dismissed by calling [[dismiss]] with the code the dismissal
 * reports; that code rides [[onDismiss]] and is what [[exec]] returns. The
 * dialog's [[UiComponent.text]] is its title, and writing it renames the
 * dialog. Like every other widget here, a programmatic dismissal is the only
 * thing that reports — there is no user gesture that bypasses [[dismiss]].
 */
trait UiDialog extends UiComponent:
  /** The dialog's title; also reported by [[UiComponent.text]]. */
  def title: String
  def title_=(s: String): Unit

  /** Show the dialog modelessly and return immediately. */
  def open(): Unit

  /**
   * Run the dialog modally, blocking the calling thread until the dialog is
   * dismissed, then return the result code the dismissal reported. The same
   * code arrives on [[onDismiss]].
   */
  def exec(): Int

  /** Dismiss the dialog with `code`, firing [[onDismiss]]. */
  def dismiss(code: Int): Unit

  /**
   * Register a listener fired when the dialog is dismissed, carrying the result
   * code. Returns a de-registration token.
   */
  def onDismiss(listener: DialogEvent => Unit): Subscription

  /** Remove a previously registered dismiss listener. */
  def offDismiss(sub: Subscription): Unit

/**
 * An alert / message box — `NSAlert` on macOS, a `MessageBox` on Windows, a
 * `GtkMessageDialog` on Linux.
 *
 * An alert is a short message (optionally with an informative sub-line) and a
 * row of buttons, shown *modally*: [[exec]] blocks until the user clicks one of
 * the buttons and returns that button's index (0-based, in the order the
 * buttons were added). The same index arrives on [[onButton]].
 *
 * The alert's [[UiComponent.text]] is its message, and writing it replaces the
 * message. Buttons are fixed at creation — a message box's buttons are part of
 * the question it asks, so they are not changed afterwards.
 */
trait UiAlert extends UiComponent:
  /** The alert's main message; also reported by [[UiComponent.text]]. */
  def message: String
  def message_=(s: String): Unit

  /** The alert's secondary, informative line (may be empty). */
  def informativeText: String
  def informativeText_=(s: String): Unit

  /** The button titles, in the order they were added. */
  def buttons: Seq[String]

  /**
   * Run the alert modally, blocking the calling thread until the user clicks a
   * button, then return that button's index (0-based). The same index arrives
   * on [[onButton]].
   */
  def exec(): Int

  /**
   * Register a listener fired when the user clicks a button, carrying the
   * clicked button's index. Returns a de-registration token.
   */
  def onButton(listener: AlertEvent => Unit): Subscription

  /** Remove a previously registered button listener. */
  def offButton(sub: Subscription): Unit

/**
 * A control that produces an event when the user activates it.
 * Common to buttons, check boxes, menu items, etc.
 */
trait ActionComponent extends UiComponent:
  /** Register a listener fired on activation. Returns a de-registration token. */
  def onAction(listener: ActionEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offAction(sub: Subscription): Unit

/**
 * A component that reports key presses and releases.
 *
 * Keyboard focus decides which component receives key events: on macOS a
 * component must be the window's first responder (and the window key) before
 * real key events reach it. Press and release are separate listeners because a
 * shortcut is usually matched on the press.
 */
trait KeyComponent extends UiComponent:
  /** Register a listener fired when a key is pressed. Returns a de-registration token. */
  def onKeyDown(listener: KeyEvent => Unit): Subscription

  /** Remove a previously registered key-down listener. */
  def offKeyDown(sub: Subscription): Unit

  /** Register a listener fired when a key is released. Returns a de-registration token. */
  def onKeyUp(listener: KeyEvent => Unit): Subscription

  /** Remove a previously registered key-up listener. */
  def offKeyUp(sub: Subscription): Unit

/**
 * A component that reports keyboard focus gained and lost.
 *
 * Focus decides which component receives key events: a component gains focus
 * when it becomes the window's first responder and loses it when that changes.
 * Gain and loss are separate listeners because a component usually cares about
 * one of them (e.g. start an animation on gain, stop it on loss). Each
 * direction carries a [[FocusEvent]] whose `focused` flag records which
 * happened.
 */
trait FocusComponent extends UiComponent:
  /** Register a listener fired when the component gains focus. Returns a token. */
  def onFocusGained(listener: FocusEvent => Unit): Subscription

  /** Remove a previously registered focus-gained listener. */
  def offFocusGained(sub: Subscription): Unit

  /** Register a listener fired when the component loses focus. Returns a token. */
  def onFocusLost(listener: FocusEvent => Unit): Subscription

  /** Remove a previously registered focus-lost listener. */
  def offFocusLost(sub: Subscription): Unit

/**
 * A component that reports pointer (mouse) input and accepts drag-and-drop.
 *
 * Unlike [[KeyComponent]], which needs keyboard focus, a mouse component needs
 * no focus: the pointer acts on whichever component is under it. The four
 * gestures — a press, a release, a move and a drag — are separate listeners,
 * because a listener usually cares about one of them (a click is a press, a
 * double-click is two presses, a drag is a press followed by moves). Each
 * gesture carries a [[MouseEvent]] with the location, the button, the click
 * count and the held modifiers.
 *
 * Drag-and-drop is the pointer input's other half: a component that accepts a
 * drop registers for the drag types it understands, and a drop delivers a
 * [[DropEvent]] carrying the dropped payload's text. A drop the component does
 * not accept never reaches [[onDragDrop]].
 */
trait MouseComponent extends UiComponent:
  /** Register a listener fired when a button is pressed. Returns a token. */
  def onMousePress(listener: MouseEvent => Unit): Subscription

  /** Remove a previously registered press listener. */
  def offMousePress(sub: Subscription): Unit

  /** Register a listener fired when a button is released. Returns a token. */
  def onMouseRelease(listener: MouseEvent => Unit): Subscription

  /** Remove a previously registered release listener. */
  def offMouseRelease(sub: Subscription): Unit

  /** Register a listener fired when the pointer moves. Returns a token. */
  def onMouseMove(listener: MouseEvent => Unit): Subscription

  /** Remove a previously registered move listener. */
  def offMouseMove(sub: Subscription): Unit

  /** Register a listener fired when the pointer moves with a button held. Returns a token. */
  def onMouseDrag(listener: MouseEvent => Unit): Subscription

  /** Remove a previously registered drag listener. */
  def offMouseDrag(sub: Subscription): Unit

  /**
   * Register a listener fired when something is dropped on the component,
   * carrying the dropped payload's text. Returns a de-registration token.
   */
  def onDragDrop(listener: DropEvent => Unit): Subscription

  /** Remove a previously registered drag-and-drop listener. */
  def offDragDrop(sub: Subscription): Unit

/**
 * A piece of non-interactive static text — `NSTextField` (label style) on
 * macOS, a `STATIC` control on Windows, `GtkLabel` on Linux.
 *
 * Labels carry no events of their own: they are the display half of a
 * controller/view pair and are updated from other widgets' event handlers.
 */
trait UiLabel extends UiComponent:
  /** Horizontal placement of the text inside the widget. */
  def alignment: Alignment
  def alignment_=(a: Alignment): Unit

  /**
   * Maximum number of display lines. `1` is a single clipped line; `0` means
   * unlimited, in which case the text wraps onto as many lines as it needs.
   */
  def maxLines: Int
  def maxLines_=(n: Int): Unit

  /** True when this label may occupy more than one line of text. */
  def isMultiline: Boolean = maxLines != 1

/**
 * A single-line editable text input — `NSTextField` (editable style) on macOS,
 * an `EDIT` control on Windows, `GtkEntry` on Linux.
 *
 * Unlike [[UiLabel]] this control *is* interactive: it reports every text
 * change so Scala can react while the user types.
 */
trait UiTextField extends UiComponent:
  /**
   * Greyed-out hint shown by the widget while its text is empty.
   * The empty string means "no placeholder".
   */
  def placeholder: String
  def placeholder_=(s: String): Unit

  /**
   * Whether the text may be edited. A read-only field is still selectable,
   * which is how a "disabled but inspectable" input behaves on every OS.
   */
  def isEditable: Boolean
  def setEditable(editable: Boolean): Unit

  /**
   * Register a listener fired whenever the text changes, carrying both the
   * previous and the new value. Returns a de-registration token.
   */
  def onTextChanged(listener: ValueChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offTextChanged(sub: Subscription): Unit

/**
 * A single-line input that hides what is typed — `NSSecureTextField` on
 * macOS, an `EDIT` control with `ES_PASSWORD` on Windows, a `GtkEntry` with
 * visibility off on Linux.
 *
 * The secure sibling of [[UiTextField]]: the same surface and the same
 * text-change event, but the widget renders every character as a bullet.
 * The Scala API still reports the real text — masking is a rendering concern
 * of the native widget, not a transformation of the value.
 */
trait UiPasswordField extends UiTextField

/**
 * A search field — `NSSearchField` on macOS, a search `EDIT` control on
 * Windows, a `GtkSearchEntry` on Linux.
 *
 * The search sibling of [[UiTextField]]: the same single-line text surface and
 * the same text-change event, plus the distinctive search behaviour — the user
 * submits what they typed, which fires [[onSearch]]. A search field carries a
 * placeholder hint while it is empty.
 *
 * As with every stateful widget here, a programmatic write ([[UiComponent.text_=`]])
 * is silent: only a user-driven edit or submission reports an event.
 */
trait UiSearchField extends UiTextField:
  /**
   * Register a listener fired when the user submits a search (presses Return),
   * carrying the activation. Returns a de-registration token.
   */
  def onSearch(listener: ActionEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSearch(sub: Subscription): Unit

/**
 * A multi-line editable text input — an `NSTextView` inside an
 * `NSScrollView` on macOS, a multiline `EDIT` control on Windows, a
 * `GtkTextView` on Linux.
 *
 * The long-form counterpart of [[UiTextField]]: the same text-change event,
 * but the content may span many lines and the widget scrolls when the text
 * outgrows its bounds.
 */
trait UiTextArea extends UiComponent:
  /**
   * Whether the text may be edited. Like [[UiTextField]], a read-only area
   * keeps its content inspectable; the difference is that the content is
   * multi-line and scrollable rather than a single clipped line.
   */
  def isEditable: Boolean
  def setEditable(editable: Boolean): Unit

  /**
   * Register a listener fired whenever the text changes, carrying both the
   * previous and the new value. Returns a de-registration token.
   */
  def onTextChanged(listener: ValueChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offTextChanged(sub: Subscription): Unit

/**
 * The state of a check box.
 *
 * Every UI toolkit that has a check box also has a third, undecided state
 * (`NSControlStateValueMixed` on macOS, `BSTriState` on Windows,
 * `GTK_STATE_INDETERMINATE` on Linux), so tri-state is part of the common API
 * rather than a per-OS extra.
 */
enum CheckState(val jniValue: Int):
  /** Unticked. */
  case Off extends CheckState(0)
  /** Ticked. */
  case On extends CheckState(1)
  /**
   * Ticked but shown greyed out — the conventional way to say "some, but not
   * all" for a parent of a group. Only meaningful on controls that support it.
   */
  case Mixed extends CheckState(2)

  /** Whether this state represents a ticked box (on or mixed). */
  def isTicked: Boolean = this != Off

object CheckState:
  /** Decode a JNI integer back into a [[CheckState]]; unknown codes -> [[Off]]. */
  def fromJni(code: Int): CheckState = code match
    case 1 => On
    case 2 => Mixed
    case _ => Off

/**
 * A check box — `NSButton` in switch/checkbox mode on macOS, `BS_AUTOCHECKBOX`
 * on Windows, `GtkCheckButton` on Linux.
 *
 * Unlike [[ActionComponent]] a check box reports a *state* rather than a
 * one-off activation, so the event carries the new state and the state that
 * preceded it.
 */
trait UiCheckBox extends UiComponent:
  /** The current state of the box. */
  def state: CheckState
  def state_=(s: CheckState): Unit

  /** Convenience for the common "is it ticked?" question. */
  def isChecked: Boolean = state != CheckState.Off

  /**
   * Whether this control can represent [[CheckState.Mixed]]. Set by the
   * implementation from what the underlying toolkit actually supports, so
   * callers can find out before relying on it.
   */
  def supportsMixedState: Boolean

  /**
   * Register a listener fired whenever the box is toggled, carrying both the
   * state that preceded the change and the new one. Returns a
   * de-registration token.
   */
  def onStateChanged(listener: ToggleEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offStateChanged(sub: Subscription): Unit

/**
 * A toggle / switch button — `NSSwitch` on macOS, a toggle button on Windows,
 * a `GtkSwitch` on Linux.
 *
 * A switch button is a [[UiCheckBox]] in all but appearance: the same on/off
 * state and the same toggle event, rendered as a sliding switch rather than a
 * ticked box. It carries no title of its own (a bare switch), so its
 * [[UiComponent.text]] is always the empty string, and it does not support the
 * mixed state.
 *
 * As with every stateful widget here, a programmatic write ([[state_=`]]) is
 * silent: only a user-driven toggle reports an event.
 */
trait UiSwitchButton extends UiCheckBox

/**
 * A radio button — `NSButton` in radio mode on macOS, `BS_AUTORADIOBUTTON`
 * on Windows, `GtkRadioButton` on Linux.
 *
 * Unlike [[UiCheckBox]] a radio button is only meaningful inside a
 * [[UiRadioButtonGroup]]: its state is always On or Off (never Mixed), and
 * selecting it clears the group's other members.
 */
trait UiRadioButton extends UiComponent:
  /** Whether this button currently holds the group's selection. */
  def isSelected: Boolean
  def setSelected(selected: Boolean): Unit

  /**
   * Register a listener fired when the user selects this button, carrying the
   * state it moved from and to. Returns a de-registration token.
   *
   * A member cleared by the group's exclusivity fires nothing of its own:
   * only the button the user acted on reports an event.
   */
  def onStateChanged(listener: ToggleEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offStateChanged(sub: Subscription): Unit

/**
 * A mutually exclusive selection of [[UiRadioButton]]s — an AppKit
 * superview/action group on macOS, a `WS_GROUP` chain on Windows, a
 * `GtkRadioButtonGroup` on Linux.
 *
 * The group owns the exclusivity: selecting a member clears the others.
 * Programmatic changes ([[selectIndex]]) are silent, matching the other
 * stateful widgets — only user-driven selection fires events.
 */
trait UiRadioButtonGroup extends UiDisposable:
  /** Stable identifier for this group, used to route native events. */
  def id: Long

  /** The group's members, in creation order. */
  def buttons: Seq[UiRadioButton]

  /** The index of the selected member, or -1 when nothing is selected. */
  def selectedIndex: Int

  /**
   * Select the member at `index`, clearing the others. Silent: no events
   * fire, so a listener cannot observe its own programmatic write.
   */
  def selectIndex(index: Int): Unit

  /** The currently selected member, if any. */
  def selected: Option[UiRadioButton]

  /**
   * Register a listener fired when the user changes the selection, carrying
   * the index of the newly selected member. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit

/**
 * A drop-down list — `NSComboBox` on macOS, a `CBS_DROPDOWN` /
 * `CBS_DROPDOWNLIST` combo box on Windows, a `GtkComboBox` on Linux.
 *
 * A combo box shows one item at a time and reveals the rest in a drop-down.
 * It may be *editable* (the user may type an arbitrary value into the field)
 * or read-only (the user may only pick from the list). Choosing an item from
 * the drop-down fires [[onSelectionChanged]].
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setItems]]) is silent: only a user-driven
 * selection reports an event.
 */
trait UiComboBox extends UiComponent:
  /** The items in the drop-down list, in order. */
  def items: Seq[String]
  def setItems(items: Seq[String]): Unit

  /**
   * Whether the user may type an arbitrary value into the field, or may only
   * pick from the list. A non-editable combo box always shows one of its items.
   */
  def isEditable: Boolean
  def setEditable(editable: Boolean): Unit

  /** The index of the currently selected item, or -1 when none is selected. */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The currently selected item, if any. */
  def selectedItem: Option[String]

  /**
   * Register a listener fired when the user changes the selection, carrying
   * the index of the newly selected item. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit

/**
 * A list box — `NSTableView` (single column) on macOS, a `LBS_STANDARD`
 * `ListBox` on Windows, a `GtkTreeView` on Linux.
 *
 * Unlike [[UiComboBox]] the whole list is always visible: the user scrolls to
 * an item and picks it, and the pick fires [[onSelectionChanged]]. There is no
 * typed value — [[UiComponent.text]] reports the selected item (empty when
 * nothing is selected), and writing it selects the first matching item.
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setItems]] / [[UiComponent.text_=`]]) is silent:
 * only a user-driven selection reports an event. Replacing the list with
 * [[setItems]] clears the selection.
 */
trait UiListBox extends UiComponent:
  /** The items in the list, in order. */
  def items: Seq[String]
  def setItems(items: Seq[String]): Unit

  /** The index of the currently selected item, or -1 when none is selected. */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The currently selected item, if any. */
  def selectedItem: Option[String]

  /**
   * Register a listener fired when the user changes the selection, carrying
   * the index of the newly selected item. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit

/**
 * A table / grid — a multi-column `NSTableView` on macOS, a `SysListView32`
 * in report mode on Windows, a `GtkTreeView` with columns on Linux.
 *
 * The table is the list box's foundation generalized to several columns: the
 * user scrolls to a row and picks it, and the pick fires
 * [[onSelectionChanged]]. [[columns]] are the header titles and [[rows]] the
 * grid of cell values (one value per column; rows may be ragged, and the
 * cells render blanks for what a row does not hold).
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setColumns]] / [[setRows]] / [[UiComponent.text_=`]])
 * is silent: only a user-driven pick reports an event. Replacing the grid with
 * [[setRows]] clears the selection; replacing only the headers with
 * [[setColumns]] keeps it (the rows — and their indices — are untouched).
 * [[UiComponent.text]] reports the selected row's cells joined with `" | "`,
 * and writing it selects the first row whose joined cells match.
 */
trait UiTable extends UiComponent:
  /** The column headers, in order. */
  def columns: Seq[String]
  def setColumns(columns: Seq[String]): Unit

  /** The grid's rows: each row is the sequence of cell values, one per column. */
  def rows: Seq[Seq[String]]
  def setRows(rows: Seq[Seq[String]]): Unit

  /** The index of the currently selected row, or -1 when none is selected. */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The cells of the currently selected row, if any. */
  def selectedRow: Option[Seq[String]]

  /**
    * Register a listener fired when the user changes the selection, carrying
    * the index of the newly selected row. Returns a de-registration token.
    */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit

/**
 * A node of a [[UiTree]]. `parent` is the flat index of the node's parent —
 * its position in the tree's [[UiTree.nodes]] sequence — and `-1` marks a
 * root. The flat index is the node's own position in that sequence.
 */
final case class TreeNode(label: String, parent: Int)

/**
 * A tree view — a hierarchical `NSOutlineView` on macOS, a `SysTreeView32` on
 * Windows, a `GtkTreeView` on Linux.
 *
 * A tree is the table's foundation given a hierarchy: [[nodes]] is a flat
 * sequence in which each node carries its [[TreeNode.label]] and the flat
 * index of its [[TreeNode.parent]] (`-1` for a root), and the native widget
 * renders it as a hierarchy with disclosure triangles. The user expands and
 * collapses branches and picks a node, and the pick fires
 * [[onSelectionChanged]]. A node nested inside a collapsed branch is not a
 * visible row, so it cannot be picked until its branch is expanded.
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setNodes]] / [[setExpanded]] / [[UiComponent.text_=`]])
 * is silent: only a user-driven pick reports an event. Replacing the tree with
 * [[setNodes]] collapses every node and clears the selection.
 * [[UiComponent.text]] reports the selected node's label (empty when nothing
 * is selected), and writing it selects the first node whose label matches.
 */
trait UiTree extends UiComponent:
  /** The tree's nodes in flat order; each carries its parent's flat index. */
  def nodes: Seq[TreeNode]
  def setNodes(nodes: Seq[TreeNode]): Unit

  /**
   * Whether the node at `index` is expanded (its children are visible). An
   * out-of-range index is not expanded. Writing it expands or collapses the
   * node silently — expansion is not a user gesture the tree reports.
   */
  def isExpanded(index: Int): Boolean
  def setExpanded(index: Int, expanded: Boolean): Unit

  /** The index of the currently selected node, or -1 when none is selected. */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The currently selected node, if any. */
  def selectedNode: Option[TreeNode]

  /**
    * Register a listener fired when the user changes the selection, carrying
    * the index of the newly selected node. Returns a de-registration token.
    */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit

/**
 * An outline / expandable list — a columnar `NSBrowser` on macOS.
 *
 * The browser is the tree's flat node model rendered a different way: the same
 * [[TreeNode]] sequence drives it, but the hierarchy is shown as COLUMNS
 * instead of an indented tree. Selecting a node reveals its children in the
 * next column (Finder's column view), so the "expand" of a branch is the pick
 * itself and there is no separate expand/collapse state. The pick fires
 * [[onSelectionChanged]].
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setNodes]] / [[UiComponent.text_=`]]) is silent:
 * only a user-driven pick reports an event. Replacing the hierarchy with
 * [[setNodes]] reloads the browser and clears the selection. [[UiComponent.text]]
 * reports the selected node's label (empty when nothing is selected), and
 * writing it selects the first node whose label matches, revealing its
 * ancestors.
 */
trait UiBrowser extends UiComponent:
  /** The browser's nodes in flat order; each carries its parent's flat index. */
  def nodes: Seq[TreeNode]
  def setNodes(nodes: Seq[TreeNode]): Unit

  /**
   * The index of the currently selected node — the deepest selection — or -1
   * when none is selected. Writing it selects the node, revealing its
   * ancestors; an out-of-range index is ignored.
   */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The currently selected node, if any. */
  def selectedNode: Option[TreeNode]

  /**
   * Register a listener fired when the user changes the selection, carrying
   * the index of the newly selected node. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit

/**
 * An image / icon view — `NSImageView` on macOS, a static image control on
 * Windows, a `GtkImage` / `GtkIconView` on Linux.
 *
 * The image view shows an image and reports a click on it. [[image]] is the
 * image's bytes (the encoded image data, e.g. PNG); writing it replaces the
 * displayed image. An image view has no title: [[UiComponent.text]] is always
 * empty and writing it is ignored.
 *
 * Clicking the image fires [[onAction]] (inherited from [[ActionComponent]]).
 * As with every stateful widget here, a programmatic write ([[image_=`]]) is
 * silent: only a user-driven click reports an event.
 */
trait UiImageView extends UiComponent with ActionComponent:
  /**
   * The image's bytes — the encoded image data (e.g. PNG). Writing replaces the
   * displayed image; an empty array clears it. The bytes round-trip exactly.
   */
  def image: Array[Byte]
  def image_=(bytes: Array[Byte]): Unit

/**
 * A segmented control — `NSSegmentedControl` on macOS, a segmented button on
 * Windows, a `GtkStackSwitcher` / segmented box on Linux.
 *
 * A segmented control presents a row of labelled segments and lets the user
 * pick exactly one; the pick fires [[onSelectionChanged]]. There is no typed
 * value: [[UiComponent.text]] reports the selected segment (empty when none is
 * selected), and writing it selects the first matching segment.
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setSegments]] / [[UiComponent.text_=`]]) is
 * silent: only a user-driven pick reports an event. Replacing the segments
 * with [[setSegments]] clears the selection.
 */
trait UiSegmentedControl extends UiComponent:
  /** The control's segments, in order. */
  def segments: Seq[String]
  def setSegments(segments: Seq[String]): Unit

  /** The index of the currently selected segment, or -1 when none is selected. */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The currently selected segment, if any. */
  def selectedSegment: Option[String]

  /**
   * Register a listener fired when the user changes the selection, carrying
   * the index of the newly selected segment. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit

/**
 * A rating / star control — a row of stars on macOS (built from star buttons,
 * since AppKit has no dedicated rating control), a rating control on Windows,
 * a rating box on Linux.
 *
 * A rating control displays `maxRating` stars and lets the user rate by
 * clicking one; the rating fires [[onRatingChanged]] carrying the new rating.
 * [[UiComponent.text]] reports the rating rendered as a string, and writing it
 * parses back and moves the rating. The rating is clamped to `0..maxRating`
 * (`0` means unrated), the behaviour every OS toolkit gives a rating control.
 *
 * As with every stateful widget here, a programmatic write ([[rating_=`]] /
 * [[UiComponent.text_=`]]) is silent: only a user-driven rating reports an
 * event, and re-rating the same value stays silent.
 */
trait UiRatingControl extends UiComponent:
  /** The number of stars the control displays; fixed at creation. */
  def maxRating: Int

  /** The current rating, always within `0..maxRating` (`0` = unrated). */
  def rating: Int
  def rating_=(r: Int): Unit

  /**
   * Register a listener fired when the user changes the rating, carrying the
   * new rating. Returns a de-registration token.
   */
  def onRatingChanged(listener: RatingChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offRatingChanged(sub: Subscription): Unit

/**
 * A slider — `NSSlider` on macOS, a trackbar on Windows, a `GtkScale` on
 * Linux.
 *
 * A slider presents a range of numeric values and lets the user pick one by
 * dragging a knob. Picking a value fires [[onValueChanged]] carrying both the
 * value it replaced and the new one. [[UiComponent.text]] reports the value
 * rendered as a string, and writing it parses back and moves the knob.
 *
 * The range is part of the control: [[minValue_=`]] and [[maxValue_=`]] widen
 * or narrow it, and [[value_=`]] clamps an out-of-range write to the range
 * rather than ignoring it (the behaviour every OS toolkit gives a slider).
 *
 * As with every stateful widget here, a programmatic write
 * ([[value_=`]] / [[UiComponent.text_=`]]) is silent: only a user-driven pick
 * reports an event.
 */
trait UiSlider extends UiComponent:
  /** The smallest value the slider presents. */
  def minValue: Double
  def minValue_=(v: Double): Unit

  /** The largest value the slider presents. */
  def maxValue: Double
  def maxValue_=(v: Double): Unit

  /** The currently selected value, always within [[minValue]]..[[maxValue]]. */
  def value: Double
  def value_=(v: Double): Unit

  /** Whether the slider runs top-to-bottom rather than left-to-right. */
  def isVertical: Boolean
  def setVertical(vertical: Boolean): Unit

  /**
   * How many tick marks the slider draws. `0` (the default) draws none; the
   * marks are visual guidance for the user and do not clamp [[value_=`]].
   */
  def numberOfTickMarks: Int
  def setNumberOfTickMarks(count: Int): Unit

  /**
   * Register a listener fired when the user changes the value, carrying both
   * the value it replaced and the new one. Returns a de-registration token.
   */
  def onValueChanged(listener: NumericChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offValueChanged(sub: Subscription): Unit

/**
 * A progress bar — `NSProgressIndicator` on macOS, a `msctls_progress32`
 * control on Windows, a `GtkProgressBar` on Linux.
 *
 * A progress bar reports how far a task has got. It is **determinate** (a
 * value within [[minValue]]..[[maxValue]]) or **indeterminate** (the task's
 * progress is unknown, so the bar shows motion instead). Setting
 * [[setIndeterminate]] starts the toolkit's indeterminate animation where one
 * exists.
 *
 * The bar fires no events of its own: it is the display half of a task, not a
 * control the user operates. [[UiComponent.text]] reports the value rendered
 * as a string, and writing it parses back and moves the bar.
 *
 * As with every stateful widget here, a programmatic write
 * ([[value_=`]] / [[UiComponent.text_=`]]) simply moves the bar; an
 * out-of-range value is clamped to the range rather than ignored.
 */
trait UiProgressBar extends UiComponent:
  /** The smallest value the bar represents. */
  def minValue: Double
  def minValue_=(v: Double): Unit

  /** The largest value the bar represents. */
  def maxValue: Double
  def maxValue_=(v: Double): Unit

  /**
   * The progress so far, always within [[minValue]]..[[maxValue]]. Meaningful
   * while the bar is determinate; the bar may still hold a value while it is
   * indeterminate.
   */
  def value: Double
  def value_=(v: Double): Unit

  /**
   * Whether the bar shows indeterminate progress (motion instead of a value).
   * A freshly created bar is determinate.
   */
  def isIndeterminate: Boolean
  def setIndeterminate(indeterminate: Boolean): Unit

/**
 * A spin box / numeric stepper — `NSStepper` on macOS, an `msctls_updown32`
 * control on Windows, a `GtkSpinButton` on Linux.
 *
 * A spin box presents a numeric range and lets the user step through it: each
 * step moves the value by [[increment]] (wrapping at the ends where the
 * toolkit does so). Stepping fires [[onValueChanged]] carrying both the value
 * it replaced and the new one. [[UiComponent.text]] reports the value rendered
 * as a string, and writing it parses back and moves the value.
 *
 * The range and step are part of the control: [[minValue_=`]] /
 * [[maxValue_=`]] / [[increment_=`]] reshape it, and [[value_=`]] clamps an
 * out-of-range write to the range rather than ignoring it.
 *
 * As with every stateful widget here, a programmatic write
 * ([[value_=`]] / [[UiComponent.text_=`]]) is silent: only a user-driven step
 * reports an event.
 */
trait UiSpinBox extends UiComponent:
  /** The smallest value the spin box presents. */
  def minValue: Double
  def minValue_=(v: Double): Unit

  /** The largest value the spin box presents. */
  def maxValue: Double
  def maxValue_=(v: Double): Unit

  /** The step one user action moves the value by. */
  def increment: Double
  def increment_=(v: Double): Unit

  /** The current value, always within [[minValue]]..[[maxValue]]. */
  def value: Double
  def value_=(v: Double): Unit

  /**
   * Register a listener fired when the user steps the value, carrying both the
   * value it replaced and the new one. Returns a de-registration token.
   */
  def onValueChanged(listener: NumericChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offValueChanged(sub: Subscription): Unit

/**
 * A date picker / time picker — `NSDatePicker` on macOS, a `SysDateTimePick32`
 * control on Windows, a `GtkDatePicker` / `GtkScale` on Linux.
 *
 * A date picker lets the user pick a date (and, where the control shows one, a
 * time). Picking fires [[onValueChanged]] carrying both the instant it replaced
 * and the new one, as epoch milliseconds. [[UiComponent.text]] reports that
 * instant rendered as a string, and writing it parses back and moves the pick.
 *
 * The value is an **instant**, not a calendar field: epoch milliseconds are
 * unambiguous and round-trip exactly, whereas a wall-clock date would depend on
 * the picker's calendar and time zone.
 *
 * As with every stateful widget here, a programmatic write
 * ([[dateValue_=`]] / [[UiComponent.text_=`]]) is silent: only a user-driven
 * pick reports an event.
 */
trait UiDatePicker extends UiComponent:
  /**
   * The picked instant, as milliseconds since the Unix epoch. Writing a value
   * moves the pick; the control holds whatever instant it is given.
   */
  def dateValue: Long
  def dateValue_=(millis: Long): Unit

  /**
   * Register a listener fired when the user changes the picked instant,
   * carrying both the instant it replaced and the new one, as epoch
   * milliseconds. Returns a de-registration token.
   */
  def onValueChanged(listener: DateChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offValueChanged(sub: Subscription): Unit

/**
 * A colour well / colour chooser — `NSColorWell` on macOS, a `ChooseColor`
 * dialog on Windows, a `GtkColorButton` on Linux.
 *
 * A colour well shows the colour it holds and lets the user change it; the
 * change fires [[onColorChanged]] carrying both the colour it replaced and the
 * new one. [[UiComponent.text]] reports the colour as a hex string, and writing
 * it parses back and replaces the colour.
 *
 * The colour is an [[Rgb]]: red, green, blue and alpha components, each in the
 * `0.0`–`1.0` range. As with every stateful widget here, a programmatic write
 * ([[color_=`]] / [[UiComponent.text_=`]]) is silent: only a user-driven change
 * reports an event.
 */
trait UiColorWell extends UiComponent:
  /**
   * The colour the well holds. Writing a colour replaces it; the components are
   * each in the `0.0`–`1.0` range.
   */
  def color: Rgb
  def color_=(c: Rgb): Unit

  /**
   * Register a listener fired when the user changes the colour, carrying both
   * the colour it replaced and the new one. Returns a de-registration token.
   */
  def onColorChanged(listener: ColorChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offColorChanged(sub: Subscription): Unit

/**
 * A font chooser — the font panel on macOS, a `ChooseFont` dialog on Windows,
 * a `GtkFontButton` / `GtkFontChooserDialog` on Linux.
 *
 * A font chooser holds a [[Font]] (a family and a point size) and lets the
 * user change it. Changing it fires [[onFontChanged]] carrying both the font it
 * replaced and the new one. [[UiComponent.text]] reports the font as
 * `"<family> <size>"`, and writing it parses back and replaces the font.
 * [[showChooser]] opens the toolkit's font chooser.
 *
 * As with every stateful widget here, a programmatic write ([[font_=`]] /
 * [[UiComponent.text_=`]]) is silent: only a user-driven change reports an
 * event.
 */
trait UiFontChooser extends UiComponent:
  /**
   * The font the chooser holds. Writing a font replaces it.
   */
  def font: Font
  def font_=(f: Font): Unit

  /**
   * Register a listener fired when the user changes the font, carrying both the
   * font it replaced and the new one. Returns a de-registration token.
   */
  def onFontChanged(listener: FontChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offFontChanged(sub: Subscription): Unit

  /**
   * Open the toolkit's font chooser so the user can pick a font. The picked
   * font arrives through [[onFontChanged]].
   */
  def showChooser(): Unit

/**
 * A file chooser — the open/save panels on macOS, a `GetOpenFileName` dialog
 * on Windows, a `GtkFileChooserDialog` on Linux.
 *
 * A file chooser lets the user pick a file. Picking fires [[onFileChosen]]
 * carrying the picked file's path. [[UiComponent.text]] reports the path, and
 * writing it replaces the path. [[showChooser]] opens the toolkit's file
 * chooser.
 *
 * As with every stateful widget here, a programmatic write ([[path_=`]] /
 * [[UiComponent.text_=`]]) is silent: only a user-driven pick reports an
 * event.
 */
trait UiFileChooser extends UiComponent:
  /**
   * The path of the file the chooser holds, or the empty string when nothing
   * has been picked. Writing a path replaces it.
   */
  def path: String
  def path_=(p: String): Unit

  /**
   * Register a listener fired when the user picks a file, carrying the picked
   * file's path. Returns a de-registration token.
   */
  def onFileChosen(listener: FileChosenEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offFileChosen(sub: Subscription): Unit

  /**
   * Open the toolkit's file chooser so the user can pick a file. The picked
   * file arrives through [[onFileChosen]].
   */
  def showChooser(): Unit

/**
 * A folder chooser — the open panel restricted to directories on macOS, a
 * `BrowseForFolder` dialog on Windows, a `GtkFileChooserDialog` in directory
 * mode on Linux.
 *
 * A folder chooser is a [[UiFileChooser]] whose chooser picks directories
 * instead of files: the same path, the same [[onFileChosen]] event and the same
 * [[showChooser]], only the native panel differs.
 */
trait UiFolderChooser extends UiFileChooser

/**
 * One drawing command on a [[UiCanvas]] — the minimal algebra of shapes a
 * canvas can render: a stroked line, and a rectangle or oval that is either
 * stroked or filled. Coordinates are in the canvas's own coordinate space (the
 * toolkit's, so the origin convention belongs to the OS module — AppKit's is
 * the bottom-left), and each shape carries the [[Rgb]] colour it is drawn in.
 */
sealed trait CanvasCommand

object CanvasCommand:
  /** A straight line from `(x1, y1)` to `(x2, y2)`, stroked in `color`. */
  final case class Line(x1: Double, y1: Double, x2: Double, y2: Double, color: Rgb)
      extends CanvasCommand

  /**
   * A rectangle at `(x, y)` of the given size, stroked or filled in `color`.
   */
  final case class Rect(
      x: Double,
      y: Double,
      width: Double,
      height: Double,
      color: Rgb,
      filled: Boolean
  ) extends CanvasCommand

  /**
   * An oval inscribed in the rectangle at `(x, y)` of the given size, stroked
   * or filled in `color`.
   */
  final case class Oval(
      x: Double,
      y: Double,
      width: Double,
      height: Double,
      color: Rgb,
      filled: Boolean
  ) extends CanvasCommand

/**
 * A custom drawing surface — a self-painting `NSControl` (an `NSView`
 * subclass) on macOS, a custom-painted control on Windows, a `GtkDrawingArea`
 * on Linux.
 *
 * A canvas renders a sequence of [[CanvasCommand]]s: the app supplies the
 * shapes (lines, rectangles and ovals, each with a colour), the toolkit paints
 * them, and [[commands]] reads the sequence back — the commands round-trip
 * exactly. Writing [[commands]] replaces the drawing and schedules a repaint.
 *
 * A canvas carries no events of its own (like [[UiLabel]]): it is a pure
 * display surface, and its interactive sibling is the [[UiImageView]]'s click.
 * It has no title: [[UiComponent.text]] is always empty and writing it is
 * ignored.
 */
trait UiCanvas extends UiComponent:
  /**
   * The drawing commands, in paint order. Writing replaces the sequence and
   * repaints; the commands round-trip exactly.
   */
  def commands: Seq[CanvasCommand]
  def commands_=(cmds: Seq[CanvasCommand]): Unit

/**
 * A web view — `WKWebView` on macOS, a `WebBrowser` control on Windows, a
 * `WebKitGTK` web view on Linux.
 *
 * A web view displays an HTML page: [[html]] is the page's HTML, and writing
 * it replaces the displayed page (the HTML round-trips exactly — the bytes
 * that come back are the bytes that went in).
 *
 * A web view carries no events of its own here: it is the display half of the
 * page, and the page-load completion is an asynchronous, run-loop-driven
 * notification that this bridge's synchronous, run-loop-free test model
 * deliberately leaves out. It has no title: [[UiComponent.text]] is always
 * empty and writing it is ignored.
 */
trait UiWebView extends UiComponent:
  /**
   * The page's HTML. Writing replaces the displayed page; the HTML
   * round-trips exactly.
   */
  def html: String
  def html_=(s: String): Unit

/**
 * A tab strip — an `NSTabView` on macOS, a `SysTabControl32` on Windows, a
 * `GtkNotebook` on Linux.
 *
 * A tab strip shows exactly one tab at a time: [[tabs]] are the tab labels, and
 * the user picks a tab, which fires [[onSelectionChanged]]. [[UiComponent.text]]
 * reports the selected tab's label (empty when there are no tabs), and writing
 * it selects the first matching tab.
 *
 * As with every stateful widget here, a programmatic write
 * ([[selectedIndex_=`]] / [[setTabs]] / [[UiComponent.text_=`]]) is silent:
 * only a user-driven pick reports an event. A tab strip always shows exactly one
 * tab, so replacing the list with [[setTabs]] selects the first tab (an empty
 * list selects nothing), and it cannot be deselected.
 */
trait UiTabStrip extends UiComponent:
  /** The tab labels, in order. */
  def tabs: Seq[String]
  def setTabs(tabs: Seq[String]): Unit

  /** The index of the currently selected tab, or -1 when there are no tabs. */
  def selectedIndex: Int
  def selectedIndex_=(index: Int): Unit

  /** The currently selected tab's label, if any. */
  def selectedTab: Option[String]

  /**
   * Register a listener fired when the user changes the selection, carrying the
   * index of the newly selected tab. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit

/**
 * A periodic timer — a GCD dispatch-source timer on macOS (AppKit's `NSTimer`
 * only fires from a run loop; a GCD timer is driven by GCD's own threads and
 * fires without one), a `SetTimer` on Windows, a `g_timeout_add` on Linux.
 *
 * A timer is headless: it has no view, no geometry and no parent — it is a
 * periodic callback, not a widget. While it runs it fires [[onTick]] every
 * [[intervalMs]] milliseconds; the interval is fixed at creation.
 *
 * [[start]] makes the timer tick — the first tick lands a full interval after
 * it — and [[stop]] makes it fall silent again; both are no-ops when the timer
 * is already in that state. A running timer keeps ticking for the lifetime of
 * the process unless stopped, so callers stop the timers they start.
 *
 * The tick fires on the timer's own dispatch queue, not the UI thread: a
 * periodic callback is time-driven, and the queue that guarantees it is the
 * one that needs no run loop. A listener that touches UI must hop to the UI
 * thread itself.
 */
trait UiTimer extends UiDisposable:
  /** Stable identifier, echoed back on every tick event. */
  def id: Long

  /** The tick interval in milliseconds; fixed at creation. */
  def intervalMs: Int

  /** Whether the timer is currently ticking. */
  def isRunning: Boolean

  /** Start ticking; a no-op when already running. */
  def start(): Unit

  /** Stop ticking; a no-op when already stopped. */
  def stop(): Unit

  /**
   * Register a listener fired on every tick while the timer runs. Returns a
   * de-registration token.
   */
  def onTick(listener: TickEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offTick(sub: Subscription): Unit

/**
 * A top-level menu in the menu bar — the named menu that hangs from the bar.
 *
 * A menu is created by [[UiMenuBar.addMenu]] and taken back out by
 * [[UiMenuBar.removeMenu]]; it exists as part of the bar it was added to. Its
 * title is the label the bar shows for it, and writing the title renames it.
 *
 * What the menu drops down is its [[items]]: plain [[UiMenuItem]] lines,
 * [[UiMenu.addSeparator separator]] lines, tickable [[UiCheckMenuItem check
 * items]] and the mutually exclusive [[UiRadioMenuItem radio items]] of a
 * [[UiMenuRadioGroup]]. They are added in order and reported back in that
 * order, so the dropdown mirrors the order they were added.
 */
trait UiMenu extends UiDisposable:
  /** Stable identifier for this menu. */
  def id: Long

  /** The menu's title — the label the menu bar shows for it. */
  def title: String
  def title_=(s: String): Unit

  /** The menu's items, in the order they were added. */
  def items: Seq[UiMenuItem]

  /** Append a plain menu item named `title` and return it. */
  def addItem(title: String): UiMenuItem

  /** Append a separator line to the menu and return it. */
  def addSeparator(): UiMenuItem

  /**
   * Append a tickable check item named `title` and return it. `checked` is its
   * initial state.
   */
  def addCheckItem(title: String, checked: Boolean): UiCheckMenuItem

  /**
   * Create an empty radio group whose members this menu will host. The group
   * owns the exclusivity: selecting one of its [[UiRadioMenuItem radio items]]
   * clears the others.
   */
  def addRadioGroup(): UiMenuRadioGroup

  /**
   * Append a radio item named `title` to the menu and make it a member of
   * `group`. `selected` is its initial selection; the group keeps at most one
   * member selected.
   */
  def addRadioItem(title: String, group: UiMenuRadioGroup, selected: Boolean): UiRadioMenuItem

  /**
   * Remove an item from the menu. An item the menu does not hold — one that was
   * already removed, or that belongs to another menu — is left alone.
   */
  def removeItem(item: UiMenuItem): Unit

/**
 * The application menu bar — the bar of named menus across the top of the
 * screen.
 *
 * On macOS the menu bar is application-global: there is exactly one
 * (`NSApp.mainMenu`) and every window shares it, so the per-window menu of
 * other toolkits is this one bar. (Windows and Linux attach a menu bar to each
 * window; on macOS the same structure serves every window.)
 *
 * Like a [[UiTimer]] a menu bar is headless: it has no geometry and no parent
 * of its own — it belongs to the application, not to a window. Its structure
 * is its top-level menus, in the order they were added: [[addMenu]] appends a
 * named menu and returns it, [[removeMenu]] takes one back out, and [[menus]]
 * reports them all.
 */
trait UiMenuBar extends UiDisposable:
  /** Stable identifier for this menu bar. */
  def id: Long

  /** The bar's top-level menus, in the order they were added. */
  def menus: Seq[UiMenu]

  /** Append a top-level menu named `title` to the bar and return it. */
  def addMenu(title: String): UiMenu

  /**
   * Remove a top-level menu from the bar. A menu the bar does not hold — one
   * that was already removed, or that belongs to another bar — is left alone.
   */
  def removeMenu(menu: UiMenu): Unit

/**
 * A single item in a menu's dropdown — a plain line of text that, when the user
 * activates it, fires an [[ActionEvent]].
 *
 * Like the menu and menu bar it belongs to, a menu item is headless: it has no
 * geometry and no parent of its own — it is a line in a dropdown, not a widget
 * in a window. Its title is the label the dropdown shows for it, and writing the
 * title renames it.
 */
trait UiMenuItem extends UiDisposable:
  /** Stable identifier for this menu item. */
  def id: Long

  /** The item's title — the label the dropdown shows for it. */
  def title: String
  def title_=(s: String): Unit

  /**
   * Register a listener fired when the user activates the item. Returns a
   * de-registration token.
   */
  def onAction(listener: ActionEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offAction(sub: Subscription): Unit

/**
 * A menu item that can be ticked — a check item.
 *
 * Unlike a plain [[UiMenuItem]], whose event is a one-off activation, a check
 * item reports the state it moved to, together with the state it moved from. As
 * with every stateful control, a programmatic write ([[checked_=`]]) is silent:
 * only a user-driven toggle reports an event.
 */
trait UiCheckMenuItem extends UiMenuItem:
  /** Whether the item is currently ticked. */
  def checked: Boolean
  def checked_=(checked: Boolean): Unit

  /** Convenience for the common "is it ticked?" question. */
  def isChecked: Boolean = checked

  /**
   * Register a listener fired whenever the item is toggled, carrying both the
   * state that preceded the change and the new one. Returns a de-registration
   * token.
   */
  def onStateChanged(listener: ToggleEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offStateChanged(sub: Subscription): Unit

/**
 * A menu item that represents one member of a mutually exclusive selection — a
 * radio item.
 *
 * A radio item is created inside a [[UiMenuRadioGroup]] and is always On or Off:
 * selecting it clears the group's other members. A member cleared by the group's
 * exclusivity fires nothing of its own: only the item the user acted on reports
 * an event.
 */
trait UiRadioMenuItem extends UiMenuItem:
  /** Whether this item currently holds the group's selection. */
  def selected: Boolean
  def setSelected(selected: Boolean): Unit

  /**
   * Register a listener fired when the user selects this item, carrying the
   * state it moved from and to. Returns a de-registration token.
   */
  def onStateChanged(listener: ToggleEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offStateChanged(sub: Subscription): Unit

/**
 * A mutually exclusive selection of [[UiRadioMenuItem]]s.
 *
 * The group owns the exclusivity: selecting a member clears the others.
 * Programmatic changes ([[selectIndex]]) are silent, matching the other stateful
 * controls — only user-driven selection fires events.
 */
trait UiMenuRadioGroup:
  /** Stable identifier for this group, used to route native events. */
  def id: Long

  /** The group's members, in creation order. */
  def items: Seq[UiRadioMenuItem]

  /** The index of the selected member, or -1 when nothing is selected. */
  def selectedIndex: Int

  /**
   * Select the member at `index`, clearing the others. Silent: no events
   * fire, so a listener cannot observe its own programmatic write.
   */
  def selectIndex(index: Int): Unit

  /** The currently selected member, if any. */
  def selected: Option[UiRadioMenuItem]

  /**
   * Register a listener fired when the user changes the selection, carrying
   * the index of the newly selected member. Returns a de-registration token.
   */
  def onSelectionChanged(listener: SelectionChangeEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offSelectionChanged(sub: Subscription): Unit
/**
 * A pop-up / context menu — a menu that appears where the user asks for it
 * (typically a right-click / control-click on a widget) rather than hanging
 * from the menu bar.
 *
 * A context menu is created by the toolkit's factory and attached to a widget
 * with [[UiComponent.contextMenu_=]]; right-clicking that widget pops it up.
 * It can also be shown on demand, at a point, with [[popUp]].
 *
 * What the menu pops up with is its [[items]]: plain [[UiMenuItem]] lines,
 * [[UiMenu.addSeparator separator]] lines, tickable [[UiCheckMenuItem check
 * items]] and the mutually exclusive [[UiRadioMenuItem radio items]] of a
 * [[UiMenuRadioGroup]] — the same items a menu-bar [[UiMenu]] carries. They are
 * added in order and reported back in that order, so the pop-up mirrors the
 * order they were added.
 */
trait UiContextMenu extends UiDisposable:
  /** Stable identifier for this context menu. */
  def id: Long

  /** The menu's items, in the order they were added. */
  def items: Seq[UiMenuItem]

  /** Append a plain menu item named `title` and return it. */
  def addItem(title: String): UiMenuItem

  /** Append a separator line to the menu and return it. */
  def addSeparator(): UiMenuItem

  /**
   * Append a tickable check item named `title` and return it. `checked` is its
   * initial state.
   */
  def addCheckItem(title: String, checked: Boolean): UiCheckMenuItem

  /**
   * Create an empty radio group whose members this menu will host. The group
   * owns the exclusivity: selecting one of its [[UiRadioMenuItem radio items]]
   * clears the others.
   */
  def addRadioGroup(): UiMenuRadioGroup

  /**
   * Append a radio item named `title` to the menu and make it a member of
   * `group`. `selected` is its initial selection; the group keeps at most one
   * member selected.
   */
  def addRadioItem(title: String, group: UiMenuRadioGroup, selected: Boolean): UiRadioMenuItem

  /**
   * Remove an item from the menu. An item the menu does not hold — one that was
   * already removed, or that belongs to another menu — is left alone.
   */
  def removeItem(item: UiMenuItem): Unit

  /**
   * Pop the menu up at the point (`x`, `y`) and block until it is dismissed.
   * The point is relative to the widget the menu is attached to
   * ([[UiComponent.contextMenu]]); a menu that is not attached pops up at
   * (`x`, `y`) in screen coordinates.
   */
  def popUp(x: Int, y: Int): Unit

  /**
   * The OS-native handle of this context menu, used to attach it to a widget
   * and to pop it up. Like every [[UiComponent]] handle it is an implementation
   * detail of the OS module, deliberately not part of the public API.
   */
  private[osui] def nativeHandle: Long
