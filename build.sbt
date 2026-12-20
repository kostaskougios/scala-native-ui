ThisBuild / organization := "osui"
ThisBuild / version := "0.1.0-SNAPSHOT"
ThisBuild / scalaVersion := "3.9.0"

ThisBuild / crossPaths := true

val commonScalacOptions = Seq(
  "-deprecation",
  "-feature",
  "-unchecked"
)

// JVM options for running native AppKit code.
//
// osui.native.library - absolute path of the built dylib for NativeLoader.
//
// NOTE: -XstartOnFirstThread is intentionally NOT set here. It is required for
// the interactive event pump (see MacOs.runAppInteractive) but it conflicts
// with the forked scalatest JVM, so the examples add it themselves.
lazy val nativeJvmOptions = Def.setting {
  val dir = (ThisBuild / baseDirectory).value / "macos" / "target"
  val lib = (dir / "libosui_jni.dylib").absolutePath
  Seq(
    "-Dosui.native.library=" + lib,
    "--enable-native-access=ALL-UNNAMED"
  )
}

lazy val common = (project in file("scala/common"))
  .settings(
    name := "os-ui-common",
    scalacOptions ++= commonScalacOptions,
    libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test
  )

lazy val macos = (project in file("scala/macos"))
  .dependsOn(common % "compile->compile;test->test")
  .settings(
    name := "os-ui-macos",
    scalacOptions ++= commonScalacOptions,
    libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test,
    Test / fork := true,
    Test / javaOptions ++= nativeJvmOptions.value
  )

lazy val examples = (project in file("scala/examples"))
  .dependsOn(common, macos)
  .settings(
    name := "os-ui-examples",
    scalacOptions ++= commonScalacOptions,
    Compile / mainClass := Some("osui.examples.LabelExample"),
    fork := true,
    // AppKit's event loop must run on the process main thread.
    javaOptions ++= nativeJvmOptions.value :+ "-XstartOnFirstThread"
  )

// AIDE — the plugin-based IDE (see ide-plan.md). The `ide` module is the IDE
// core: it depends only on the UI modules and never on a plugin; plugins are
// discovered at runtime via ServiceLoader (META-INF/services).

lazy val ide = (project in file("scala/ide"))
  .dependsOn(common, macos)
  .settings(
    name := "aide-core",
    scalacOptions ++= commonScalacOptions,
    libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test,
    Test / fork := true,
    Test / javaOptions ++= nativeJvmOptions.value
  )

lazy val ideSettings = (project in file("scala/ide-settings"))
  .dependsOn(ide)
  .settings(
    name := "aide-plugin-settings",
    scalacOptions ++= commonScalacOptions,
    libraryDependencies += "org.yaml" % "snakeyaml" % "2.3",
    libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test,
    Test / fork := true,
    Test / javaOptions ++= nativeJvmOptions.value
  )

lazy val ideFiles = (project in file("scala/ide-files"))
  .dependsOn(ide)
  .settings(
    name := "aide-plugin-files",
    scalacOptions ++= commonScalacOptions,
    libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test,
    Test / fork := true,
    Test / javaOptions ++= nativeJvmOptions.value
  )

lazy val ideCsv = (project in file("scala/ide-csv"))
  .dependsOn(ide)
  .settings(
    name := "aide-plugin-csv",
    scalacOptions ++= commonScalacOptions,
    libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test,
    Test / fork := true,
    Test / javaOptions ++= nativeJvmOptions.value
  )

lazy val ideXml = (project in file("scala/ide-xml"))
  .dependsOn(ide)
  .settings(
    name := "aide-plugin-xml",
    scalacOptions ++= commonScalacOptions,
    libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test,
    Test / fork := true,
    Test / javaOptions ++= nativeJvmOptions.value
  )

lazy val ideGit = (project in file("scala/ide-git"))
  .dependsOn(ide)
  .settings(
    name := "aide-plugin-git",
    scalacOptions ++= commonScalacOptions,
    libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test,
    Test / fork := true,
    Test / javaOptions ++= nativeJvmOptions.value
  )

lazy val problems = (project in file("scala/problems"))
  .dependsOn(ide)
  .settings(
    name := "aide-plugin-problems",
    scalacOptions ++= commonScalacOptions,
    libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test,
    Test / fork := true,
    Test / javaOptions ++= nativeJvmOptions.value
  )

// The AIDE launcher: the only module that knows about every plugin.
lazy val aide = (project in file("scala/aide"))
  .dependsOn(ide, ideSettings, ideFiles, ideCsv, ideXml, ideGit, problems)
  .settings(
    name := "aide",
    scalacOptions ++= commonScalacOptions,
    libraryDependencies += "org.yaml" % "snakeyaml" % "2.3",
    Compile / mainClass := Some("osui.ide.Aide"),
    fork := true,
    // AppKit's event loop must run on the process main thread.
    javaOptions ++= nativeJvmOptions.value :+ "-XstartOnFirstThread" :+ "-Xdock:name=AIDE",
    libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test,
    // The forked scalatest JVM deliberately runs without
    // -XstartOnFirstThread (the specs pin their own UI thread), so its
    // options are set outright rather than inherited from the run above.
    Test / javaOptions := nativeJvmOptions.value
  )

lazy val root = (project in file("."))
  .aggregate(common, macos, examples, ide, ideSettings, ideFiles, ideCsv, ideXml, ideGit, problems, aide)
  .settings(
    publish / skip := true
  )
