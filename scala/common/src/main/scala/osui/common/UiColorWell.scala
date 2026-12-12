package osui.common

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
