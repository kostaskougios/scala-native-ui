package osui.common

/**
 * A file chooser — the open/save panels on macOS, a `GetOpenFileName` dialog
 * on Windows, a `GtkFileChooserDialog` on Linux.
 *
 * A file chooser lets the user pick a file. Picking fires [[onFileChosen]]
 * carrying the picked file's path. [[UiComponent.text]] reports the path, and
 * writing it replaces the path. [[showChooser]] opens the toolkit's file
 * chooser.
 *
 * As with every stateful widget here, a programmatic write ([[path_=`]] /
 * [[UiComponent.text_=`]]) is silent: only a user-driven pick reports an
 * event.
 */
trait UiFileChooser extends UiComponent:
  /**
   * The path of the file the chooser holds, or the empty string when nothing
   * has been picked. Writing a path replaces it.
   */
  def path: String
  def path_=(p: String): Unit

  /**
   * Register a listener fired when the user picks a file, carrying the picked
   * file's path. Returns a de-registration token.
   */
  def onFileChosen(listener: FileChosenEvent => Unit): Subscription

  /** Remove a previously registered listener. */
  def offFileChosen(sub: Subscription): Unit

  /**
   * Open the toolkit's file chooser so the user can pick a file. The picked
   * file arrives through [[onFileChosen]].
   */
  def showChooser(): Unit
