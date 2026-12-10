// Timer / periodic callback — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Timer / periodic callback
//
// AppKit's own timer (`NSTimer`) only fires from a run loop, and this bridge's
// test JVM has none, so the bridge uses a GCD dispatch-source timer instead:
// it is driven by GCD's own threads and fires with no run loop anywhere
// (probe-verified — 50 ms period ticks ~7 times in 360 ms with no run loop,
// and the process exits cleanly even with timers still running). A timer is
// headless: no view, no geometry, no parent — it is a periodic callback, not
// a widget.
//
// Four behaviours shape the macOS module (all verified with standalone
// probes):
//
//  1. A freshly created dispatch source starts SUSPENDED (zero ticks before
//     dispatch_resume), so creation leaves it suspended and `start` is what
//     makes it tick.
//  2. start/stop ride on suspend/resume (suspend stops the ticks, resume
//     restarts them, and the pairing stays balanced), so the two stay paired:
//     `start` on a running timer and `stop` on a stopped one are no-ops.
//  3. Resuming past a long stop would fire an immediate tick (the deadline is
//     absolute and has passed), so `start` re-arms the deadline first —
//     re-arming a suspended source works and defers the first tick to a full
//     interval — and the first tick always lands a full interval after
//     `start`.
//  4. The tick fires on the timer's own serial GCD queue, not the AppKit main
//     thread: a periodic callback is time-driven, and the GCD queue is the one
//     queue guaranteed to be serviced with no run loop. The fire dispatcher's
//     JVM attach/detach carries the tick to the Scala layer from that thread.
//
// The interval is fixed at creation; a non-positive interval clamps to 1 ms.
// A running timer keeps ticking for the lifetime of the process unless
// stopped, so callers stop the timers they start (the module deliberately
// never releases a native handle — resource disposal is a separate task).
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so a handle stays valid for
// the JVM's lifetime. The dispatch source is kept alive the same way (never
// dispatch_released); the target holds it as a plain `assign` pointer because
// a dispatch source is a GCD object, not an Objective-C object.
// ---------------------------------------------------------------------------

// Guards the timer targets' state (create / start / stop / isRunning). The
// fire path never takes it: it only reads the callback table (g_lock).
static pthread_mutex_t g_timerLock = PTHREAD_MUTEX_INITIALIZER;

@interface OsuiTimerTarget : NSObject

/// The GCD dispatch-source timer; suspended until `start` resumes it. Kept
/// alive by the module's never-release convention.
@property(nonatomic, assign) dispatch_source_t source;
/// The tick interval in milliseconds; fixed at creation.
@property(nonatomic, assign) jlong intervalMs;
/// 1 while the timer ticks (between `start` and `stop`).
@property(nonatomic, assign) BOOL running;

@end

@implementation OsuiTimerTarget
@end

// The timer target for the given handle, or NULL. The handle IS the target
// pointer (like every other widget's native handle), so this is a cast, not a
// lookup.
static OsuiTimerTarget *osui_timer_target(jlong handle) {
  if (handle == 0) return NULL;
  OsuiTimerTarget *t = (OsuiTimerTarget *)(intptr_t)handle;
  return [t isKindOfClass:[OsuiTimerTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Timer JNI functions
// ---------------------------------------------------------------------------

// Creates a headless timer that ticks every `intervalMs` milliseconds. The
// timer starts SUSPENDED (a fresh dispatch source starts suspended,
// probe-verified): `start` is what makes it tick. A non-positive interval
// clamps to 1 ms — a timer that ticks "never" or "instantly" is a programming
// error, and a zero/negative period is undefined for the timer source.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTimerCreate(JNIEnv *env, jobject thiz,
    jint intervalMs) {
  (void)thiz;
  osui_store_vm(env);

  jlong ms = intervalMs > 0 ? intervalMs : 1;

  pthread_mutex_lock(&g_timerLock);

  OsuiTimerTarget *target = [[OsuiTimerTarget alloc] init];
  target.intervalMs = ms;
  target.running = NO;

  dispatch_queue_t queue = dispatch_queue_create("osui.timer", DISPATCH_QUEUE_SERIAL);
  dispatch_source_t source =
      dispatch_source_create(DISPATCH_SOURCE_TYPE_TIMER, 0, 0, queue);
  uint64_t intervalNs = (uint64_t)ms * 1000ull * 1000ull;
  dispatch_source_set_timer(source,
      dispatch_time(DISPATCH_TIME_NOW, (int64_t)intervalNs), intervalNs, 0);

  // The tick fires on the timer's own queue; the fire dispatcher carries it to
  // the Scala layer (attaching to the JVM from this thread if needed). The
  // block captures the handle by value — no Objective-C object is captured.
  jlong handle = (jlong)(intptr_t)target;
  dispatch_source_set_event_handler(source, ^{
    osui_fire_tick(handle);
  });
  target.source = source;
  // A fresh source starts suspended (probe-verified); no resume here —
  // `start` is what makes it tick.

  pthread_mutex_unlock(&g_timerLock);

  return handle;
}

// Starts the timer ticking. The first tick lands a full interval after this
// call: `start` re-arms the deadline first (probe-verified: re-arming a
// suspended source works and defers the first tick), so a start after a long
// stop does not fire an immediate tick (a resume past a passed deadline would,
// probe-verified). Starting an already-running timer is a no-op, which keeps
// the suspend/resume pairing balanced.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTimerStart(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  pthread_mutex_lock(&g_timerLock);
  OsuiTimerTarget *target = osui_timer_target(handle);
  if (target && !target.running) {
    uint64_t intervalNs = (uint64_t)target.intervalMs * 1000ull * 1000ull;
    dispatch_source_set_timer(target.source,
        dispatch_time(DISPATCH_TIME_NOW, (int64_t)intervalNs), intervalNs, 0);
    dispatch_resume(target.source);
    target.running = YES;
  }
  pthread_mutex_unlock(&g_timerLock);
}

// Stops the timer: no further ticks until `start`. Stopping an already-stopped
// timer is a no-op, which keeps the suspend/resume pairing balanced (a
// dispatch source's suspend count is a counter; an unbalanced resume would
// leave the timer stuck suspended).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTimerStop(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  pthread_mutex_lock(&g_timerLock);
  OsuiTimerTarget *target = osui_timer_target(handle);
  if (target && target.running) {
    dispatch_suspend(target.source);
    target.running = NO;
  }
  pthread_mutex_unlock(&g_timerLock);
}

// Whether the timer is currently ticking (between `start` and `stop`).
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTimerIsRunning(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  pthread_mutex_lock(&g_timerLock);
  OsuiTimerTarget *target = osui_timer_target(handle);
  jboolean running = (target && target.running) ? JNI_TRUE : JNI_FALSE;
  pthread_mutex_unlock(&g_timerLock);
  return running;
}

// ---------------------------------------------------------------------------
// Timer: Scala tick callback registration
// ---------------------------------------------------------------------------
// Owns its own registration table and TickCallback contract: a tick is
// neither a click nor a value change, so it routes through its own dispatch.
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTimerSetTickCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_tickCount; i++) {
    if (g_ticks[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_ticks[slot].callback) (*env)->DeleteGlobalRef(env, g_ticks[slot].callback);
      if (g_ticks[slot].cls)      (*env)->DeleteGlobalRef(env, g_ticks[slot].cls);
      if (slot != g_tickCount - 1) g_ticks[slot] = g_ticks[g_tickCount - 1];
      memset(&g_ticks[g_tickCount - 1], 0, sizeof(OsuiTimerReg));
      g_tickCount--;
    }
  } else {
    if (slot < 0) {
      if (g_tickCount == g_tickCap) {
        int newCap = g_tickCap ? g_tickCap * 2 : 16;
        OsuiTimerReg *grown = (OsuiTimerReg *)realloc(g_ticks,
            (size_t)newCap * sizeof(OsuiTimerReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_ticks   = grown;
        g_tickCap = newCap;
      }
      slot = g_tickCount++;
      memset(&g_ticks[slot], 0, sizeof(OsuiTimerReg));
    }
    if (g_ticks[slot].callback) (*env)->DeleteGlobalRef(env, g_ticks[slot].callback);
    if (g_ticks[slot].cls)      (*env)->DeleteGlobalRef(env, g_ticks[slot].cls);
    g_ticks[slot].handle   = handle;
    g_ticks[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_ticks[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}