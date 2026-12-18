# Plan — Cross-OS Scala ↔ Native UI Bridge

This project exposes the native UI toolkit of each OS behind a common Scala API.
Scala calls native code through **JNI**; each OS module implements the `common`
traits. Targets: **macOS** (AppKit), **Windows** (Win32), **Linux** (GTK).

Legend: `[x]` implemented, `[ ]` not yet implemented.

Status: All currently planned UI library tasks are complete and archived in
`ui-lib-plan-done.md`. Windows and Linux implementations remain deferred as
specified in `ui-lib-task.md`.

## Remaining work

No currently planned tasks remain. Add new work items here when a UI gap is identified.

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

