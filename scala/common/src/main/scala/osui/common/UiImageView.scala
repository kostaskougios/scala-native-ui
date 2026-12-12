package osui.common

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
