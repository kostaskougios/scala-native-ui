// Progress bar — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Progress bar (NSProgressIndicator)
//
// A progress bar is display-only: it fires no events, so there is no callback
// registration and no simulate helper. Two AppKit behaviours shape the bridge
// (both verified with standalone probes):
//
// 1. NSProgressIndicator is an NSView, NOT an NSControl — it has no native
//    enabled state. The user's enabled intent is therefore remembered on a
//    target and round-tripped, the same way the text views remember their
//    editable/enabled switches; there is no native switch to apply it to.
// 2. A freshly created indicator is INDETERMINATE by default. The bridge
//    creates it determinate (the common case, and what makes `value`
//    meaningful from the start) and pairs setIndeterminate: with
//    startAnimation:/stopAnimation: so an indeterminate bar actually shows
//    motion. Both animation calls are safe with no run loop, and an
//    un-stopped animation thread does not keep the process alive.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the bar it
// serves.
// ---------------------------------------------------------------------------

@interface OsuiProgressBarTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The user's enabled intent; the control has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;
@end

@implementation OsuiProgressBarTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _userEnabled = YES;
  }
  return self;
}

@end

// The target for the progress bar with the given handle, or NULL. Must be
// called on the main thread (the dictionary is main-thread only), which is
// always the case inside an osui_on_main block.
static OsuiProgressBarTarget *osui_progress_target(jlong handle) {
  if (!g_progressTargets) return NULL;
  OsuiProgressBarTarget *t = g_progressTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiProgressBarTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Progress bar JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nProgressBarCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSProgressIndicator *bar = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      bar = [[NSProgressIndicator alloc] initWithFrame:frame];
      // A freshly created indicator is indeterminate by default; the bridge
      // starts determinate so `value` is meaningful from the outset.
      [bar setIndeterminate:NO];
      [bar setStyle:NSProgressIndicatorStyleBar];

      OsuiProgressBarTarget *target =
          [[OsuiProgressBarTarget alloc] initWithHandle:(jlong)(intptr_t)bar];

      if (!g_progressTargets) g_progressTargets = [[NSMutableDictionary alloc] init];
      g_progressTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)bar]] = target;

      osui_attach_view(parentView, bar);
    }
  });
  return (jlong)(intptr_t)bar;
}

// The range round-trips on the control.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetMinValue(JNIEnv *env,
    jobject thiz, jlong handle, jdouble min) {
  (void)thiz;
  osui_store_vm(env);
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setMinValue:(double)min];
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nProgressBarGetMinValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = bar.minValue; });
  return (jdouble)v;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle, jdouble max) {
  (void)thiz;
  osui_store_vm(env);
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setMaxValue:(double)max];
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nProgressBarGetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = bar.maxValue; });
  return (jdouble)v;
}

// A programmatic write moves the bar; an out-of-range value is clamped into
// the range by AppKit itself, not ignored. The bar fires no events, so there
// is nothing to suppress and no remembered value to keep in step.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value) {
  (void)thiz;
  osui_store_vm(env);
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setDoubleValue:(double)value];
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nProgressBarGetValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = bar.doubleValue; });
  return (jdouble)v;
}

// Setting indeterminate also starts/stops the native animation, so an
// indeterminate bar actually shows motion. Both calls are safe with no run
// loop (verified with a standalone probe).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetIndeterminate(JNIEnv *env,
    jobject thiz, jlong handle, jboolean indeterminate) {
  (void)thiz;
  osui_store_vm(env);
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setIndeterminate:(BOOL)indeterminate];
    if (indeterminate) {
      [bar startAnimation:nil];
    } else {
      [bar stopAnimation:nil];
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nProgressBarIsIndeterminate(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return JNI_FALSE;
  __block BOOL v = NO;
  osui_on_main(^{ v = [bar isIndeterminate]; });
  return (jboolean)v;
}

// The control has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the target.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiProgressBarTarget *target = osui_progress_target(handle);
    if (target) target.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nProgressBarIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiProgressBarTarget *target = osui_progress_target(handle);
    e = target ? target.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nProgressBarIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [bar isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (bar) {
    osui_on_main(^{ frame = [bar frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

