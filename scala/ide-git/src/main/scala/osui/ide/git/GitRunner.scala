package osui.ide.git

import java.nio.file.Path
import scala.sys.process.{Process, ProcessLogger}
import scala.util.control.NonFatal

/**
 * The result of one `git` command: the exit code it ended with, what it wrote
 * to standard out and to standard error. A result is a description, never a
 * failure — [[isSuccess]] tells the caller whether the command ran clean, and
 * the streams carry whatever it said either way.
 */
final case class GitResult(exitCode: Int, out: String, err: String):
  /** Whether the command ran successfully (exit code zero). */
  def isSuccess: Boolean = exitCode == 0

/**
 * Runs the `git` command in a directory and describes what happened. It never
 * throws: a missing `git`, a directory that is not a repository, a command that
 * fails — every one of these is a [[GitResult]] the plugin reports, so a git
 * problem is never an IDE problem. The streams are captured as they arrive, so
 * a command that writes as it runs is read in full.
 */
object GitRunner:

  /**
   * Run `git <args…>` with `dir` as the working directory, waiting for it to
   * finish. The exit code, standard out and standard error come back in a
   * [[GitResult]]; a `git` that cannot be run at all is a result with a
   * non-zero code and the reason in `err`.
   */
  def run(dir: Path, args: String*): GitResult =
    try
      val out = new StringBuilder
      val err = new StringBuilder
      val log = ProcessLogger(
        line => out.synchronized(out.append(line).append('\n')),
        line => err.synchronized(err.append(line).append('\n'))
      )
      val code = Process("git" +: args, dir.toFile).!(log)
      GitResult(code, out.toString, err.toString)
    catch
      case t if NonFatal(t) => GitResult(-1, "", describe(t))

  /**
   * Whether `dir` sits inside a configured git work tree — the question that
   * decides whether the project is a repository the Git menu serves. Answered
   * by `git rev-parse --is-inside-work-tree`: a repository says `true`,
   * anything else (not a repository, no `git`) is `false`.
   */
  def isRepo(dir: Path): Boolean =
    val r = run(dir, "rev-parse", "--is-inside-work-tree")
    r.isSuccess && r.out.trim == "true"

  private def describe(t: Throwable): String =
    val msg = t.getMessage
    if msg == null || msg.isEmpty then t.getClass.getSimpleName else msg