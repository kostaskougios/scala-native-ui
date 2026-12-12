package osui.common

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
