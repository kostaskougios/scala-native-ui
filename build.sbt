ThisBuild / organization := "osui"
ThisBuild / version := "0.1.0-SNAPSHOT"
ThisBuild / scalaVersion := "3.10.1"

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
    Compile / mainClass := Some("osui.examples.ButtonExample"),
    fork := true,
    // AppKit's event loop must run on the process main thread.
    javaOptions ++= nativeJvmOptions.value :+ "-XstartOnFirstThread"
  )

lazy val root = (project in file("."))
  .aggregate(common, macos, examples)
  .settings(
    name := "os-ui-to-scala-bridge",
    publish / skip := true
  )
