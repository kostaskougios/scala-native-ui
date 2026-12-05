ThisBuild / organization := "osui"
ThisBuild / version := "0.1.0-SNAPSHOT"
ThisBuild / scalaVersion := "3.10.1"

ThisBuild / crossPaths := true

val commonScalacOptions = Seq(
  "-deprecation",
  "-feature",
  "-unchecked"
)

// A reusable task that yields the JVM option pointing at the built dylib.
lazy val nativeLibraryOption = Def.setting {
  val dir = (ThisBuild / baseDirectory).value / "macos" / "target"
  Seq(s"-Dosui.native.library=${(dir / "libosui_jni.dylib").absolutePath}")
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
    Test / javaOptions ++= nativeLibraryOption.value
  )

lazy val examples = (project in file("scala/examples"))
  .dependsOn(common, macos)
  .settings(
    name := "os-ui-examples",
    scalacOptions ++= commonScalacOptions,
    Compile / mainClass := Some("osui.examples.ButtonExample"),
    fork := true,
    javaOptions ++= nativeLibraryOption.value
  )

lazy val root = (project in file("."))
  .aggregate(common, macos, examples)
  .settings(
    name := "os-ui-to-scala-bridge",
    publish / skip := true
  )