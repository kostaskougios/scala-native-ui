package osui.ide

import java.nio.file.Path

/** Severity displayed by the Problems view. */
enum ProblemSeverity:
  case Error, Warning, Information

/** A diagnostic reported by an IDE plugin. Offsets are zero-based characters. */
final case class IdeProblem(
    source: String,
    message: String,
    severity: ProblemSeverity = ProblemSeverity.Error,
    path: Option[Path] = None,
    line: Option[Int] = None,
    column: Option[Int] = None,
    offset: Option[Int] = None
)

/** A plugin callback for activating one of its Problems rows. */
trait ProblemHandler:
  def onProblemActivated(problem: IdeProblem): Unit

/** Default location for a plugin panel when AIDE creates its first workspace. */
enum PanelPlacement:
  case Left, Bottom
