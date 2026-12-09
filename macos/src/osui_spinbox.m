// Spin box — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Spin box / numeric stepper (NSStepper)
//
// An NSStepper reports value changes through its target/action mechanism,
// exactly like the slider: AppKit sends the action when the user steps the
// value, and never for a programmatic `setDoubleValue:` (verified with a
// standalone probe). The bridge therefore keeps an OsuiSpinBoxTarget as the
// control's action target; its `osuiSpinBoxAction:` is the real AppKit action
// method, and it remembers the last value so the event can carry both the
// replaced and the new one. Programmatic writes update that memory silently.
//
// The value-change dispatch (the g_values registration table and
// osui_fire_value_change) is shared with the slider: a spin box reports the
// same NumericChangeEvent, so both route through the same dispatch.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the spin box
// it serves. The control holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

@interface OsuiSpinBoxTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h value:(double)v;

/// The value the control held before the current change; the action reports it
/// as the replaced value.
@property(nonatomic) double lastValue;

/// The real AppKit action method: sent by AppKit when the user steps the value.
- (void)osuiSpinBoxAction:(NSStepper *)sender;
@end

@implementation OsuiSpinBoxTarget

- (instancetype)initWithHandle:(jlong)h value:(double)v {
  if (self = [super init]) {
    self->handle = h;
    _lastValue = v;
  }
  return self;
}

- (void)osuiSpinBoxAction:(NSStepper *)sender {
  double current = sender.doubleValue;
  double previous = self.lastValue;
  self.lastValue = current;
  osui_fire_value_change(self->handle, previous, current);
}

@end

// The target for the spin box with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiSpinBoxTarget *osui_spin_target(jlong handle) {
  if (!g_spinTargets) return NULL;
  OsuiSpinBoxTarget *t = g_spinTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiSpinBoxTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Spin box JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSpinBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSStepper *spin = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      spin = [[NSStepper alloc] initWithFrame:frame];
      OsuiSpinBoxTarget *target = [[OsuiSpinBoxTarget alloc]
          initWithHandle:(jlong)(intptr_t)spin value:spin.doubleValue];
      [spin setTarget:target];
      [spin setAction:@selector(osuiSpinBoxAction:)];

      if (!g_spinTargets) g_spinTargets = [[NSMutableDictionary alloc] init];
      g_spinTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)spin]] = target;

      osui_attach_view(parentView, spin);
    }
  });
  return (jlong)(intptr_t)spin;
}

// The range and step round-trip on the control. A range change can move the
// current value (AppKit clamps it into the new range), so the remembered last
// value follows whatever the control now holds — the next user step must report
// the value it actually replaced.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetMinValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble min) {
  (void)thiz;
  osui_store_vm(env);
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setMinValue:(double)min];
    OsuiSpinBoxTarget *target = osui_spin_target(handle);
    if (target) target.lastValue = spin.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetMinValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = spin.minValue; });
  return (jdouble)v;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetMaxValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble max) {
  (void)thiz;
  osui_store_vm(env);
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setMaxValue:(double)max];
    OsuiSpinBoxTarget *target = osui_spin_target(handle);
    if (target) target.lastValue = spin.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = spin.maxValue; });
  return (jdouble)v;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetIncrement(JNIEnv *env, jobject thiz,
    jlong handle, jdouble increment) {
  (void)thiz;
  osui_store_vm(env);
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setIncrement:(double)increment];
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetIncrement(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = spin.increment; });
  return (jdouble)v;
}

// A programmatic write is silent (AppKit sends no action for it), but the
// remembered value still has to follow the control or the next user step would
// report a stale "old". An out-of-range value is clamped into the range by
// AppKit itself, not ignored.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value) {
  (void)thiz;
  osui_store_vm(env);
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setDoubleValue:(double)value];
    OsuiSpinBoxTarget *target = osui_spin_target(handle);
    if (target) target.lastValue = spin.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = spin.doubleValue; });
  return (jdouble)v;
}

// The stepper is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSpinBoxIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [spin isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSpinBoxIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [spin isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (spin) {
    osui_on_main(^{ frame = [spin frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Spin box: Scala value-change callback registration
// ---------------------------------------------------------------------------
// Shares the slider's registration table and ValueCallback contract: a spin
// box reports the same NumericChangeEvent, so both route through the same
// dispatch. At most one registration per native handle; a NULL callback removes
// it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetValueChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_valueCount; i++) {
    if (g_values[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_values[slot].callback) (*env)->DeleteGlobalRef(env, g_values[slot].callback);
      if (g_values[slot].cls)      (*env)->DeleteGlobalRef(env, g_values[slot].cls);
      if (slot != g_valueCount - 1) g_values[slot] = g_values[g_valueCount - 1];
      memset(&g_values[g_valueCount - 1], 0, sizeof(OsuiValueReg));
      g_valueCount--;
    }
  } else {
    if (slot < 0) {
      if (g_valueCount == g_valueCap) {
        int newCap = g_valueCap ? g_valueCap * 2 : 16;
        OsuiValueReg *grown = (OsuiValueReg *)realloc(g_values,
            (size_t)newCap * sizeof(OsuiValueReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_values   = grown;
        g_valueCap = newCap;
      }
      slot = g_valueCount++;
      memset(&g_values[slot], 0, sizeof(OsuiValueReg));
    }
    if (g_values[slot].callback) (*env)->DeleteGlobalRef(env, g_values[slot].callback);
    if (g_values[slot].cls)      (*env)->DeleteGlobalRef(env, g_values[slot].cls);
    g_values[slot].handle   = handle;
    g_values[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_values[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: step the value to `value` as if the user stepped it there.
//
// This sets the value through the real control (clamped by AppKit) and then
// sends the control's real action to its real target — the same method AppKit
// sends when the user steps the value — so registration and dispatch are
// genuinely exercised. The whole path is synchronous, so the caller observes
// the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSpinBoxChange(JNIEnv *env,
    jobject thiz, jlong handle, jdouble value) {
  (void)thiz;
  osui_store_vm(env);
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiSpinBoxTarget *target = osui_spin_target(handle);
      if (!target) return;
      [spin setDoubleValue:(double)value];
      [target osuiSpinBoxAction:spin];
    }
  });
}

