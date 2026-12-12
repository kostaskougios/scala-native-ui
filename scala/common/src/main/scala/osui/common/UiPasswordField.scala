package osui.common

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
