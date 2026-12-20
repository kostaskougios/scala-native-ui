# Plan — Cross-OS Scala ↔ Native UI Bridge

This project exposes native UI through a common Scala API. Scala calls native
code through **JNI**; each OS module implements the `common` traits. The
current implementation and sbt build target **macOS** (AppKit). Windows
(Win32) and Linux (GTK) are future targets and are not currently built.

Status: All currently planned macOS UI library tasks are complete and archived
in `ui-lib-plan-done.md`. Windows and Linux implementations remain deferred as
specified in `ui-lib-task.md`.

## Remaining work

No currently planned tasks remain. Add new work items here when a UI gap is
identified.

## Build

The native AppKit/JNI library is built separately from sbt:

```sh
./macos/build-native.sh
sbt compile
sbt test
sbt examples/run
```

The script writes `macos/target/libosui_jni.dylib` for the current Mac
architecture. `sbt compile` and `sbt test` cover the Scala modules aggregated
by the root project; they do not build the dylib. Tests and examples that load
native code require that library to exist. The examples project runs
`osui.examples.LabelExample` by default.

## Notes / gotchas

### macOS threading
On modern JDKs the Java `main` method runs on a *spawned* thread, not the
process main thread. Consequences:
1. Every AppKit call is marshalled onto GCD's main dispatch queue.
2. The event loop must run on the process main thread, so the `examples`
   project adds `-XstartOnFirstThread`. Entering the loop without it traps
   with `EXC_BREAKPOINT` in `NSUpdateCycleInitialize`.
3. `-XstartOnFirstThread` is deliberately NOT applied to the scalatest JVM —
   it conflicts with the forked test runner. Synchronous JNI tests do not
   need the event loop.

### JNI callback descriptors
A fire dispatcher resolves its callback method with `GetMethodID` using a
hand-written JNI descriptor, so the descriptor's arity must match the Scala
method exactly (one type char per parameter). A mismatch makes `GetMethodID`
return `NULL` — the fire is silently skipped (the listener never runs) — and
leaves a pending `NoSuchMethodError` that escapes uncaught on the firing
thread, which surfaces as a stray `Exception in thread "Thread-N"` rather than
a test failure. Keep each descriptor comment next to the `GetMethodID` call in
lockstep with the trait it mirrors (e.g. `KeyCallback` is
`(JLjava/lang/String;II)V`: handle, key, keycode, modifiers).

