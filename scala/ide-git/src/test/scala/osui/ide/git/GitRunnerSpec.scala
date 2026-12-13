package osui.ide.git

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * GitRunner against a real `git`: a temporary repository that was genuinely
 * initialised, and plain directories that are not. Every command here is a real
 * subprocess, so the specs describe what git actually says — exit codes,
 * standard out, standard error — and what the runner makes of a directory it
 * cannot even enter.
 */
class GitRunnerSpec extends AnyFlatSpec with Matchers:

  /** A real git repository: initialised, with an identity set locally. */
  private def makeRepo(): Path =
    val dir = Files.createTempDirectory("aide-git-repo")
    GitRunner.run(dir, "init", "-q")
    GitRunner.run(dir, "config", "user.name", "AIDE Test")
    GitRunner.run(dir, "config", "user.email", "aide@test.invalid")
    dir

  /** A plain directory that is not a git repository. */
  private def makePlain(): Path = Files.createTempDirectory("aide-git-plain")

  "GitRunner" should "recognise a repository" in:
    val dir = makeRepo()
    GitRunner.isRepo(dir) shouldBe true

  it should "not recognise a plain directory as a repository" in:
    GitRunner.isRepo(makePlain()) shouldBe false

  it should "not recognise a directory that does not exist" in:
    val missing = Files.createTempDirectory("aide-git-root").resolve("no-such-dir")
    GitRunner.isRepo(missing) shouldBe false

  it should "capture the exit code and the streams of a clean command" in:
    val dir = makeRepo()
    val result = GitRunner.run(dir, "status")
    result.exitCode shouldBe 0
    result.isSuccess shouldBe true
    result.out should include("branch")

  it should "describe a failing command with its exit code and standard error" in:
    val result = GitRunner.run(makePlain(), "status")
    result.isSuccess shouldBe false
    result.exitCode should not be 0
    result.err should include("not a git repository")

  it should "run the whole stage-and-commit flow" in:
    val dir = makeRepo()
    Files.writeString(dir.resolve("note.txt"), "hello", StandardCharsets.UTF_8)

    val staged = GitRunner.run(dir, "add", "-A")
    staged.isSuccess shouldBe true

    val committed = GitRunner.run(dir, "commit", "-m", "first message")
    committed.isSuccess shouldBe true

    val log = GitRunner.run(dir, "log", "--oneline")
    log.isSuccess shouldBe true
    log.out should include("first message")