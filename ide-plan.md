# AIDE plan

AIDE is a Scala 3 IDE built on the `common` and macOS `macos` UI modules.
Its core provides the window, menu, editor, project and plugin frameworks.
File management, settings, language support and Git integration are plugins.

## Modules

| Module | Role |
| --- | --- |
| `scala/common` | Shared Scala UI API |
| `scala/macos` | AppKit implementation through JNI |
| `scala/ide` | IDE core and plugin host |
| `scala/ide-settings` | YAML settings, key bindings and themes |
| `scala/ide-files` | Project file tree |
| `scala/ide-csv` | CSV editor support |
| `scala/ide-xml` | XML highlighting, completion and formatting |
| `scala/ide-git` | Git menu and command integration |
| `scala/problems` | Shared Problems panel for diagnostics from all plugins |
| `scala/aide` | Launcher, wiring the core and plugins together |
| `scala/examples` | UI component examples; `examples/run` starts `LabelExample` by default |

Plugins are discovered through `java.util.ServiceLoader`. The IDE core does
not depend on individual plugins; the `aide` launcher depends on and loads
them all.

## Build and run

The sbt build currently targets macOS. Windows and Linux modules are not in
`build.sbt` yet. sbt does not compile or link the Objective-C/JNI library; it
must be built separately when needed.

```sh
# Build libosui_jni.dylib for the current Mac architecture
./macos/build-native.sh

# Compile all Scala modules
sbt compile

# Run all aggregated ScalaTest suites (requires the native library)
sbt test

# Run AIDE or the default UI example (requires the native library)
sbt aide/run
sbt examples/run
```

The native script writes `macos/target/libosui_jni.dylib`. sbt passes that
path to forked AIDE, example and test JVMs. The interactive AIDE and example
run use `-XstartOnFirstThread` for AppKit; the forked test JVM does not.
`bin/git-pull` runs `git pull`, rebuilds the dylib when native sources change,
and runs `sbt compile` when Scala sources change.

## Planned work

No unfinished AIDE tasks are currently tracked. Completed work is archived in
[`ide-plan-done.md`](ide-plan-done.md). Add new unchecked tasks here when a
new IDE feature or fix is identified, and move each completed checklist item
to the archive.
