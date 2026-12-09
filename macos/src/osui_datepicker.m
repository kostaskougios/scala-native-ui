// Date picker — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Date picker (NSDatePicker)
//
// A date picker reports value changes through its target/action mechanism,
// exactly like the slider and the spin box: AppKit sends the action when the
// user picks an instant, and never for a programmatic `setDateValue:`
// (verified with a standalone probe). The bridge therefore keeps an
// OsuiDatePickerTarget as the control's action target; its
// `osuiDatePickerAction:` is the real AppKit action method, and it remembers
// the last instant so the event can carry both the replaced and the new one.
// Programmatic writes update that memory silently.
//
// The picked instant is carried as epoch milliseconds, which round-trip exactly
// through NSDate (verified with a standalone probe) — a wall-clock date would
// depend on the picker's calendar and time zone. The date-change dispatch (the
// g_dates registration table and osui_fire_date_change) is separate from the
// slider's value dispatch because the payload is a Long, not a Double.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the picker it
// serves. The control holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

@interface OsuiDatePickerTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h millis:(long long)v;

/// The instant the control held before the current change; the action reports
/// it as the replaced instant.
@property(nonatomic) long long lastMillis;

/// The real AppKit action method: sent by AppKit when the user picks an instant.
- (void)osuiDatePickerAction:(NSDatePicker *)sender;
@end

@implementation OsuiDatePickerTarget

- (instancetype)initWithHandle:(jlong)h millis:(long long)v {
  if (self = [super init]) {
    self->handle = h;
    _lastMillis = v;
  }
  return self;
}

- (void)osuiDatePickerAction:(NSDatePicker *)sender {
  long long current = (long long)([sender.dateValue timeIntervalSince1970] * 1000.0);
  long long previous = self.lastMillis;
  self.lastMillis = current;
  osui_fire_date_change(self->handle, (jlong)previous, (jlong)current);
}

@end

// The target for the date picker with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiDatePickerTarget *osui_date_target(jlong handle) {
  if (!g_dateTargets) return NULL;
  OsuiDatePickerTarget *t = g_dateTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiDatePickerTarget class]] ? t : NULL;
}


// The epoch-millis <-> NSDate conversion (both directions round-trip exactly;
// verified with a standalone probe).
static NSDate *osui_date_from_millis(jlong millis) {
  return [NSDate dateWithTimeIntervalSince1970:(double)millis / 1000.0];
}

static jlong osui_millis_from_date(NSDate *date) {
  if (!date) return 0;
  return (jlong)([date timeIntervalSince1970] * 1000.0);
}

// ---------------------------------------------------------------------------
// Date picker JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nDatePickerCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSDatePicker *picker = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      picker = [[NSDatePicker alloc] initWithFrame:frame];
      OsuiDatePickerTarget *target = [[OsuiDatePickerTarget alloc]
          initWithHandle:(jlong)(intptr_t)picker
                 millis:osui_millis_from_date(picker.dateValue)];
      [picker setTarget:target];
      [picker setAction:@selector(osuiDatePickerAction:)];

      if (!g_dateTargets) g_dateTargets = [[NSMutableDictionary alloc] init];
      g_dateTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)picker]] = target;

      osui_attach_view(parentView, picker);
    }
  });
  return (jlong)(intptr_t)picker;
}

// A programmatic write is silent (AppKit sends no action for it), but the
// remembered instant still has to follow the control or the next user pick would
// report a stale "old". The control holds whatever instant it is given.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jlong millis) {
  (void)thiz;
  osui_store_vm(env);
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return;
  osui_on_main(^{
    picker.dateValue = osui_date_from_millis(millis);
    OsuiDatePickerTarget *target = osui_date_target(handle);
    if (target) target.lastMillis = osui_millis_from_date(picker.dateValue);
  });
}

JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nDatePickerGetValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return 0;
  __block jlong v = 0;
  osui_on_main(^{ v = osui_millis_from_date(picker.dateValue); });
  return (jlong)v;
}

// The picker is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  (void)env;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return;
  osui_on_main(^{
    [picker setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nDatePickerIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [picker isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return;
  osui_on_main(^{
    [picker setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nDatePickerIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [picker isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return;
  osui_on_main(^{
    [picker setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (picker) {
    osui_on_main(^{ frame = [picker frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Date picker: Scala date-change callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetValueChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_dateCount; i++) {
    if (g_dates[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_dates[slot].callback) (*env)->DeleteGlobalRef(env, g_dates[slot].callback);
      if (g_dates[slot].cls)      (*env)->DeleteGlobalRef(env, g_dates[slot].cls);
      if (slot != g_dateCount - 1) g_dates[slot] = g_dates[g_dateCount - 1];
      memset(&g_dates[g_dateCount - 1], 0, sizeof(OsuiDateReg));
      g_dateCount--;
    }
  } else {
    if (slot < 0) {
      if (g_dateCount == g_dateCap) {
        int newCap = g_dateCap ? g_dateCap * 2 : 16;
        OsuiDateReg *grown = (OsuiDateReg *)realloc(g_dates,
            (size_t)newCap * sizeof(OsuiDateReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_dates   = grown;
        g_dateCap = newCap;
      }
      slot = g_dateCount++;
      memset(&g_dates[slot], 0, sizeof(OsuiDateReg));
    }
    if (g_dates[slot].callback) (*env)->DeleteGlobalRef(env, g_dates[slot].callback);
    if (g_dates[slot].cls)      (*env)->DeleteGlobalRef(env, g_dates[slot].cls);
    g_dates[slot].handle   = handle;
    g_dates[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_dates[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: pick `millis` as if the user chose it.
//
// This sets the value through the real control and then sends the control's real
// action to its real target — the same method AppKit sends when the user picks
// an instant — so registration and dispatch are genuinely exercised. The whole
// path is synchronous, so the caller observes the event before this function
// returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateDatePickerChange(JNIEnv *env,
    jobject thiz, jlong handle, jlong millis) {
  (void)thiz;
  osui_store_vm(env);
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiDatePickerTarget *target = osui_date_target(handle);
      if (!target) return;
      picker.dateValue = osui_date_from_millis(millis);
      [target osuiDatePickerAction:picker];
    }
  });
}

