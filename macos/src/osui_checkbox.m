// Check box — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Check box
//
// An NSButton in switch mode, which renders as a check box and reports
// NSControlStateValueOn / Off / Mixed.
//
// AppKit reports only the *new* state when the user toggles, so the previous
// one is remembered on the target - the same approach the text field uses for
// its old value.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiButtonTarget and
// OsuiTextTarget), so it outlives the control it observes.
// ---------------------------------------------------------------------------

@interface OsuiCheckTarget : NSObject
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h state:(NSInteger)s;
-(void)fire:(id)sender;

// The state the control held before the last reported change. Kept as a
// property so a programmatic write can update it without firing an event.
@property(nonatomic) NSInteger lastState;
@end

@implementation OsuiCheckTarget

-(instancetype)initWithHandle:(jlong)h state:(NSInteger)s {
  if (self = [super init]) {
    self->handle = h;
    self.lastState = s;
  }
  return self;
}

// AppKit calls this when the user toggles the box.
-(void)fire:(id)sender {
  (void)sender;
  NSButton *box = (NSButton *)(intptr_t)self->handle;
  if (!box) return;
  NSInteger current = [box state];
  NSInteger previous = self.lastState;
  self.lastState = current;
  osui_fire_toggle(
      self->handle,
      osui_jni_check_state(previous),
      osui_jni_check_state(current));
}

@end

// ---------------------------------------------------------------------------
// Check box JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nCheckBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring title, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsTitle = osui_nsstring(env, title, "Check box");
  id parentView = (id)(intptr_t)parent;
  __block NSButton *box = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      box = [[NSButton alloc] initWithFrame:frame];
      [box setTitle:nsTitle];
      // Switch mode is what makes an NSButton render as a check box.
      [box setButtonType:NSButtonTypeSwitch];
      [box setBezelStyle:NSBezelStyleSmallSquare];
      [box setAllowsMixedState:YES];
      [box setState:NSControlStateValueOff];

      OsuiCheckTarget *target = [[OsuiCheckTarget alloc]
          initWithHandle:(jlong)(intptr_t)box state:NSControlStateValueOff];
      [box setTarget:target];
      [box setAction:@selector(fire:)];

      osui_attach_view(parentView, box);
    }
  });
  return (jlong)(intptr_t)box;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [box setTitle:nsTitle];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nCheckBoxGetTitle(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  __block NSString *t = @"";
  if (box) {
    osui_on_main(^{ t = [box title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetState(JNIEnv *env, jobject thiz,
    jlong handle, jint state) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setState:osui_ns_check_state(state)];
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nCheckBoxGetState(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  __block NSInteger st = NSControlStateValueOff;
  if (box) {
    osui_on_main(^{ st = [box state]; });
  }
  return (jint)osui_jni_check_state(st);
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCheckBoxSupportsMixedState(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return JNI_FALSE;
  __block BOOL mixed = NO;
  osui_on_main(^{ mixed = [box allowsMixedState]; });
  return (jboolean)mixed;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCheckBoxIsEnabled(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [box isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCheckBoxIsVisible(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [box isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (box) {
    osui_on_main(^{ frame = [box frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Check box: Scala toggle callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetStateChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_toggleCount; i++) {
    if (g_toggles[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_toggles[slot].callback) (*env)->DeleteGlobalRef(env, g_toggles[slot].callback);
      if (g_toggles[slot].cls)      (*env)->DeleteGlobalRef(env, g_toggles[slot].cls);
      if (slot != g_toggleCount - 1) g_toggles[slot] = g_toggles[g_toggleCount - 1];
      memset(&g_toggles[g_toggleCount - 1], 0, sizeof(OsuiToggleReg));
      g_toggleCount--;
    }
  } else {
    if (slot < 0) {
      if (g_toggleCount == g_toggleCap) {
        int newCap = g_toggleCap ? g_toggleCap * 2 : 16;
        OsuiToggleReg *grown = (OsuiToggleReg *)realloc(g_toggles,
            (size_t)newCap * sizeof(OsuiToggleReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_toggles   = grown;
        g_toggleCap = newCap;
      }
      slot = g_toggleCount++;
      memset(&g_toggles[slot], 0, sizeof(OsuiToggleReg));
    }
    if (g_toggles[slot].callback) (*env)->DeleteGlobalRef(env, g_toggles[slot].callback);
    if (g_toggles[slot].cls)      (*env)->DeleteGlobalRef(env, g_toggles[slot].cls);
    g_toggles[slot].handle   = handle;
    g_toggles[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_toggles[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: toggle a check box as if the user clicked it.
//
// A real click needs an event loop and keyboard/mouse focus, which the
// synchronous JNI tests do not have. This flips the state and routes it
// through the same Scala callback the real toggle reaches, so the
// registration and dispatch logic is genuinely exercised.
//
// The check box's action target keeps its own `lastState`, so it is looked up
// and updated here too - otherwise the next real click would report a stale
// "previous" state.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateToggle(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;

  __block jint previous = 0;
  __block jint current = 0;
  osui_on_main(^{
    @autoreleasepool {
      OsuiCheckTarget *target = (OsuiCheckTarget *)[box target];
      NSInteger before = [box state];
      // Off -> On, and anything else -> Off. Mixed toggles to On, which is what
      // AppKit itself does when the user clicks a mixed box.
      NSInteger next = (before == NSControlStateValueOn)
                        ? NSControlStateValueOff
                        : NSControlStateValueOn;
      [box setState:next];
      // Keep the remembered state in step with the control.
      if ([target isKindOfClass:[OsuiCheckTarget class]]) {
        target.lastState = next;
      }
      previous = osui_jni_check_state(before);
      current  = osui_jni_check_state(next);
    }
  });

  osui_fire_toggle(handle, previous, current);
}

