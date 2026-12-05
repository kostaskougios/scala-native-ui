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