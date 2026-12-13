package osui.common

/**
 * A save chooser — the save panel on macOS, a `GetSaveFileName` dialog on
 * Windows, a `GtkFileChooserDialog` in save mode on Linux.
 *
 * A save chooser is a [[UiFileChooser]] whose chooser picks a destination for
 * the document being saved: the same path, the same [[onFileChosen]] event and
 * the same [[showChooser]], only the native panel differs. The pick fires
 * [[onFileChosen]] carrying the chosen path; an existing path pre-fills the
 * panel's name field.
 */
trait UiSaveChooser extends UiFileChooser