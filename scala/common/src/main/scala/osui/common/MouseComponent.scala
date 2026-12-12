package osui.common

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
