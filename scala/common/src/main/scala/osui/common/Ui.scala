package osui.common

/**
 * The root of the widget hierarchy. Every OS-specific widget implements this
 * trait. Implementations live in the per-OS modules and call into native code
 * via JNI.
 */
trait UiComponent {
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
}

/** A component that can hold child components. */
trait UiContainer extends UiComponent {
  def children: Seq[UiComponent]
  def add(child: UiComponent): Unit
  def remove(child: UiComponent): Unit
}

/** A top-level window. */
trait UiWindow extends UiContainer {
  def title: String
  def title_=(s: String): Unit

  /** Show the window (making it key/frontmost if possible). */
  def open(): Unit
  /** Hide the window without destroying it. */
  def show(): Unit
  /** Close and release the window. */
  def close(): Unit

  /**
   * Register a listener fired when the user closes the window (by clicking the
   * close button, pressing ⌘W, or calling [[close]]). Examples use this to
   * know when to stop the application's event loop.
   */
  def onClose(listener: () => Unit): Subscription
}

/**
 * A control that produces an event when the user activates it.
 * Common to buttons, check boxes, menu items, etc.
 */
trait ActionComponent extends UiComponent {
  /** Register a listener fired on activation. Returns a de-registration token. */
  def onAction(listener: ActionEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offAction(sub: Subscription): Unit
}

/**
 * A piece of non-interactive static text — `NSTextField` (label style) on
 * macOS, a `STATIC` control on Windows, `GtkLabel` on Linux.
 *
 * Labels carry no events of their own: they are the display half of a
 * controller/view pair and are updated from other widgets' event handlers.
 */
trait UiLabel extends UiComponent {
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
}


/**
 * A single-line editable text input — `NSTextField` (editable style) on macOS,
 * an `EDIT` control on Windows, `GtkEntry` on Linux.
 *
 * Unlike [[UiLabel]] this control *is* interactive: it reports every text
 * change so Scala can react while the user types.
 */
trait UiTextField extends UiComponent {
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
}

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
trait UiCheckBox extends UiComponent {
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
}
