package osui.ide.git

import osui.common.Rectangle
import osui.common.UiMenu
import osui.ide.IdeHost
import osui.ide.IdePlugin
import osui.ui.Button
import osui.ui.Dialog
import osui.ui.TextField

import java.nio.file.Path
import scala.util.control.NonFatal

/**
 * The git plugin: the open project's version control through the `git`
 * command. When the open project is a configured git repository the plugin
 * adds a "Git" menu to the menu bar — removed again when the project changes
 * to something that is not one, or closes.
 *
 * The menu's lines run git in the project directory and surface what git said
 * to the output panel: status, stage-all, commit (through a dialog that
 * carries the message), log, push and pull. Every git problem — a command
 * that fails, a `git` that cannot be run — is a reported result, never a
 * failure that stops the IDE.
 *
 * The operations run on the thread that invoked them (the UI thread): git is
 * a short-lived subprocess here, and running it inline keeps the reporting on
 * the UI thread, where the output panel is written directly. The commit
 * dialog is the one piece of native cleanup that happens off the UI thread —
 * its disposal rides a daemon thread, so no native widget is ever released
 * from inside the callback that dismisses it.
 */
final class GitPlugin extends IdePlugin:

  override def id: String = GitPlugin.PluginId
  override def name: String = GitPlugin.PluginName

  private var host: Option[IdeHost] = None

  /** The "Git" menu, while the open project is a repository. */
  private var gitMenu: Option[UiMenu] = None

  override def onLoad(host: IdeHost): Unit =
    this.host = Some(host)
    host.onProjectChanged(dir => refreshMenu(dir))

  override def onUnload(): Unit =
    removeGitMenu()
    host = None

  // --- the Git menu -----------------------------------------------------------

  /**
   * Show the Git menu exactly when the project is a repository: added on the
   * first repository, left alone when the project moves between repositories
   * (the menu is project-agnostic — the operations read the open project when
   * they run), removed when the project is not one or closes.
   */
  private def refreshMenu(dir: Option[Path]): Unit =
    val repo = dir.exists(GitRunner.isRepo)
    if repo && gitMenu.isEmpty then addGitMenu()
    else if !repo && gitMenu.isDefined then removeGitMenu()

  /** The "Git" menu and its lines, each running its git operation. */
  private def addGitMenu(): Unit =
    host.foreach: h =>
      val menu = h.menuBar.addMenu(GitPlugin.MenuTitle)
      val status = menu.addItem(GitPlugin.StatusTitle)
      status.onAction(_ => runGit("status"))
      val stage = menu.addItem(GitPlugin.StageTitle)
      stage.onAction(_ => runGit("add", "-A"))
      val commit = menu.addItem(GitPlugin.CommitTitle)
      commit.onAction(_ => showCommitDialog())
      val log = menu.addItem(GitPlugin.LogTitle)
      log.onAction(_ => runGit("log", "--oneline", "-20"))
      val push = menu.addItem(GitPlugin.PushTitle)
      push.onAction(_ => runGit("push"))
      val pull = menu.addItem(GitPlugin.PullTitle)
      pull.onAction(_ => runGit("pull"))
      gitMenu = Some(menu)

  /** Take the "Git" menu back out of the bar, if it is in. */
  private def removeGitMenu(): Unit =
    host.foreach: h =>
      gitMenu.foreach(menu => h.menuBar.removeMenu(menu))
    gitMenu = None

  // --- the operations ----------------------------------------------------------

  /**
   * Run `git <subcommand> <args…>` in the project and report what it said. A
   * command that runs clean reports its output; one that fails reports why.
   * With no project open there is nothing to run, which is reported too.
   */
  private def runGit(subcommand: String, args: String*): Unit =
    host.foreach: h =>
      h.project match
        case Some(dir) =>
          val result = GitRunner.run(dir, (subcommand +: args)*)
          if result.isSuccess then
            val out = result.out.trim
            h.reportInfo(
              if out.isEmpty then s"git $subcommand: done"
              else s"git $subcommand:\n$out"
            )
          else
            h.reportError(describeFailure(subcommand, result))
        case None =>
          h.reportError("git: no project is open")

  /**
   * Stage everything and commit it with `msg`, reporting each step. The stage
   * runs first so the commit carries the working tree's changes; a stage that
   * fails stops the commit (there is nothing to commit).
   */
  private def commit(dir: Path, msg: String, dialog: Dialog): Unit =
    host.foreach: h =>
      val staged = GitRunner.run(dir, "add", "-A")
      if !staged.isSuccess then
        h.reportError(describeFailure("add", staged))
        disposeLater(dialog)
      else
        val committed = GitRunner.run(dir, "commit", "-m", msg)
        if committed.isSuccess then
          val out = committed.out.trim
          h.reportInfo(
            if out.isEmpty then "git commit: done"
            else s"git commit:\n$out"
          )
        else
          h.reportError(describeFailure("commit", committed))
        disposeLater(dialog)

  /** A failure's report: what git said on standard error, or its exit code. */
  private def describeFailure(subcommand: String, result: GitResult): String =
    val err = result.err.trim
    if err.isEmpty then s"git $subcommand failed (exit ${result.exitCode})"
    else s"git $subcommand failed:\n$err"

  // --- the commit dialog ---------------------------------------------------------

  /**
   * The commit dialog: the message in a field, a Commit and a Cancel line.
   * Committing stages the working tree and commits it with the message; the
   * dialog is dismissed either way and released off the UI thread.
   */
  private def showCommitDialog(): Unit =
    host.foreach: h =>
      h.project match
        case Some(dir) =>
          val dialog = Dialog.create(GitPlugin.CommitDialogTitle, 440, 170)
          val field = TextField.create(
            "", dialog, Rectangle(20, 100, 400, 28),
            placeholder = GitPlugin.CommitPlaceholder
          )
          val commitBtn = Button.create(
            GitPlugin.CommitButtonTitle, dialog, Rectangle(20, 28, 130, 36)
          )
          val cancelBtn = Button.create(
            GitPlugin.CancelButtonTitle, dialog, Rectangle(160, 28, 130, 36)
          )
          dialog.add(field)
          dialog.add(commitBtn)
          dialog.add(cancelBtn)
          cancelBtn.onAction(_ =>
            dialog.dismiss(GitPlugin.CancelCode)
            disposeLater(dialog)
          )
          commitBtn.onAction(_ =>
            val msg = field.text
            dialog.dismiss(GitPlugin.CommitCode)
            if msg.trim.isEmpty then
              h.reportError("git commit: the message is empty")
              disposeLater(dialog)
            else commit(dir, msg, dialog)
          )
          dialog.open()
        case None =>
          h.reportError("git: no project is open")

  /**
   * Release a dismissed dialog off the UI thread. The disposal is a native
   * release; running it here — rather than inside the button callback that
   * dismissed the dialog — keeps no native widget from being released while
   * its own callback is still on the stack.
   */
  private def disposeLater(dialog: Dialog): Unit =
    val thread = new Thread(
      () =>
        try dialog.dispose()
        catch case t if NonFatal(t) => (),
      "aide-git-dialog-dispose"
    )
    thread.setDaemon(true)
    thread.start()

object GitPlugin:
  /** The plugin's id, as the service file names it. */
  val PluginId: String = "aide.git"

  /** The plugin's display name. */
  val PluginName: String = "Git"

  /** The top-level menu's title. */
  val MenuTitle: String = "Git"

  /** The status line's title. */
  val StatusTitle: String = "Status"

  /** The stage-all line's title. */
  val StageTitle: String = "Stage All"

  /** The commit line's title. */
  val CommitTitle: String = "Commit…"

  /** The log line's title. */
  val LogTitle: String = "Log"

  /** The push line's title. */
  val PushTitle: String = "Push"

  /** The pull line's title. */
  val PullTitle: String = "Pull"

  /** The commit dialog's title. */
  val CommitDialogTitle: String = "Commit"

  /** The commit dialog's message-field placeholder. */
  val CommitPlaceholder: String = "commit message"

  /** The commit dialog's commit button. */
  val CommitButtonTitle: String = "Commit"

  /** The commit dialog's cancel button. */
  val CancelButtonTitle: String = "Cancel"

  /** The dismissal code a committed dialog reports. */
  val CommitCode: Int = 0

  /** The dismissal code a cancelled dialog reports. */
  val CancelCode: Int = 1