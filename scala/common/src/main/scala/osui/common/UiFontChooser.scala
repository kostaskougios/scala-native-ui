package osui.common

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
