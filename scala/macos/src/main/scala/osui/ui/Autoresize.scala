package osui.ui

/**
 * The autoresizing mask bits — the AppKit `NSViewAutoresizingMask` constants
 * spelled as plain integers so they can ride the JNI bridge — plus the one
 * call that applies a mask to a widget. The widget's view then follows its
 * superview's resize according to the bits.
 *
 * A bit SET makes that margin or dimension FLEXIBLE — the margin on the named
 * side is absorbed when the superview resizes; a bit UNSET keeps it fixed
 * (probe-verified). So a view pinned to its superview's top edge in a
 * non-flipped (y-up) view carries [[MinYMargin]] — its bottom margin is the
 * flexible one — plus [[WidthSizable]] when its width should follow.
 *
 * The mask is applied to the view the parent actually holds: for a widget
 * whose handle is an inner view (a text area's text view), the native walk
 * climbs past the clip and scroll views to the outermost view of the chain,
 * so the caller always names the widget, never the intermediate views.
 */
object Autoresize:
  /** The view cannot move or resize. */
  val NotSizable: Int = 0
  /** The view's minimum-x margin is flexible. */
  val MinXMargin: Int = 1
  /** The view's width is flexible. */
  val WidthSizable: Int = 2
  /** The view's maximum-x margin is flexible. */
  val MaxXMargin: Int = 4
  /** The view's minimum-y margin is flexible. */
  val MinYMargin: Int = 8
  /** The view's height is flexible. */
  val HeightSizable: Int = 16
  /** The view's maximum-y margin is flexible. */
  val MaxYMargin: Int = 32

  /**
   * Set `component`'s view's autoresizing mask to `mask` (a combination of
   * the bits above). The mask decides how the view follows its superview's
   * resize; macOS-only, a no-op elsewhere.
   */
  def set(component: osui.common.UiComponent, mask: Int): Unit =
    Ui.nativeBridge.nViewSetAutoresizingMask(component.nativeHandle, mask)