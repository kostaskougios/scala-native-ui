package osui.common

/**
 * A folder chooser — the open panel restricted to directories on macOS, a
 * `BrowseForFolder` dialog on Windows, a `GtkFileChooserDialog` in directory
 * mode on Linux.
 *
 * A folder chooser is a [[UiFileChooser]] whose chooser picks directories
 * instead of files: the same path, the same [[onFileChosen]] event and the same
 * [[showChooser]], only the native panel differs.
 */
trait UiFolderChooser extends UiFileChooser
