// Slider — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Slider (NSSlider)
//
// A slider reports value changes through its target/action mechanism: AppKit
// sends the action to the target whenever the user moves the knob (on every
// intermediate value while `continuous`, once on release otherwise). A
// programmatic `setDoubleValue:` does NOT send the action (verified with a
// standalone probe), so programmatic writes are silent by default — but the
// target still has to remember the last value, so the next user move can
// report the value it replaced. Programmatic writes update that memory
// silently, the same way the text field keeps `lastValue` in step.
//
// The action method below is the real AppKit action method; the simulate
// helper sends it directly (AppKit offers no headless "drag the knob" API),
// so registration and dispatch are genuinely exercised.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the slider
// it serves. The slider holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

@interface OsuiSliderTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h value:(double)v;

/// The value the control held before the current change; the action reports it
/// as the replaced value.
@property(nonatomic) double lastValue;

/// The real AppKit action method: sent by AppKit when the user moves the knob.
- (void)osuiSliderAction:(NSSlider *)sender;
@end

@implementation OsuiSliderTarget

- (instancetype)initWithHandle:(jlong)h value:(double)v {
  if (self = [super init]) {
    self->handle = h;
    _lastValue = v;
  }
  return self;
}

- (void)osuiSliderAction:(NSSlider *)sender {
  double current = sender.doubleValue;
  double previous = self.lastValue;
  self.lastValue = current;
  osui_fire_value_change(self->handle, previous, current);
}

@end

// The target for the slider with the given handle, or NULL. Must be called on
// the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiSliderTarget *osui_slider_target(jlong handle) {
  if (!g_sliderTargets) return NULL;
  OsuiSliderTarget *t = g_sliderTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiSliderTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Slider JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSliderCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSSlider *slider = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      slider = [[NSSlider alloc] initWithFrame:frame];
      OsuiSliderTarget *target = [[OsuiSliderTarget alloc]
          initWithHandle:(jlong)(intptr_t)slider value:slider.doubleValue];
      [slider setTarget:target];
      [slider setAction:@selector(osuiSliderAction:)];

      if (!g_sliderTargets) g_sliderTargets = [[NSMutableDictionary alloc] init];
      g_sliderTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)slider]] = target;

      osui_attach_view(parentView, slider);
    }
  });
  return (jlong)(intptr_t)slider;
}

// The range round-trips on the control. A range change can move the current
// value (AppKit clamps it into the new range), so the remembered last value
// follows whatever the control now holds — the next user move must report the
// value it actually replaced.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetMinValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble min) {
  (void)thiz;
  osui_store_vm(env);
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setMinValue:(double)min];
    OsuiSliderTarget *target = osui_slider_target(handle);
    if (target) target.lastValue = slider.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSliderGetMinValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = slider.minValue; });
  return (jdouble)v;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetMaxValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble max) {
  (void)thiz;
  osui_store_vm(env);
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setMaxValue:(double)max];
    OsuiSliderTarget *target = osui_slider_target(handle);
    if (target) target.lastValue = slider.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSliderGetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = slider.maxValue; });
  return (jdouble)v;
}

// A programmatic write is silent (AppKit sends no action for it), but the
// remembered value still has to follow the control or the next user move would
// report a stale "old". An out-of-range value is clamped into the range by
// AppKit itself, not ignored.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value) {
  (void)thiz;
  osui_store_vm(env);
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setDoubleValue:(double)value];
    OsuiSliderTarget *target = osui_slider_target(handle);
    if (target) target.lastValue = slider.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSliderGetValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = slider.doubleValue; });
  return (jdouble)v;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetVertical(JNIEnv *env, jobject thiz,
    jlong handle, jboolean vertical) {
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setVertical:(BOOL)vertical];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSliderIsVertical(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return JNI_FALSE;
  __block BOOL v = NO;
  osui_on_main(^{ v = [slider isVertical]; });
  return (jboolean)v;
}

// Tick marks are visual guidance; the count round-trips on the control.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetNumberOfTickMarks(JNIEnv *env,
    jobject thiz, jlong handle, jint count) {
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setNumberOfTickMarks:(NSInteger)count];
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nSliderGetNumberOfTickMarks(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return 0;
  __block NSInteger n = 0;
  osui_on_main(^{ n = [slider numberOfTickMarks]; });
  return (jint)n;
}

// The slider is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSliderIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [slider isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSliderIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [slider isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (slider) {
    osui_on_main(^{ frame = [slider frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Slider: Scala value-change callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetValueChangedCallback(JNIEnv *env,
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
// Test helper: move the knob to `value` as if the user dragged it there.
//
// This sets the value through the real control (clamped by AppKit) and then
// sends the slider's real action to its real target — the same method AppKit
// sends when the user moves the knob — so registration and dispatch are
// genuinely exercised. The whole path is synchronous, so the caller observes
// the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSliderChange(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value) {
  (void)thiz;
  osui_store_vm(env);
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiSliderTarget *target = osui_slider_target(handle);
      if (!target) return;
      [slider setDoubleValue:(double)value];
      [target osuiSliderAction:slider];
    }
  });
}

