// Switch button — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Toggle / switch button (NSSwitch)
//
// A switch button is a check box in all but appearance: the same on/off state
// and the same toggle event, rendered as a sliding switch. Its native control
// is an NSSwitch, which is an NSControl (not an NSButton), so it gets its own
// action target - OsuiCheckTarget messages its handle as an NSButton and cannot
// be reused. The toggle dispatch it shares with the check box (the g_toggles
// registration table, osui_fire_toggle and ToggleCallback), because a switch
// reports the same ToggleEvent.
//
// An NSSwitch carries no title and has no true mixed state: the SDK keeps a
// Mixed write as-is (discovered by the spec — a Mixed write read back as
// Mixed), but the control can only represent Off/On, so the bridge settles a
// Mixed write as On — the ticked side — which is what keeps `supportsMixedState`
// honestly false. A programmatic write re-syncs the remembered state to what
// the control now holds, so the next real toggle never reports a stale
// "previous".
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiCheckTarget), so it outlives the
// control it observes.
// ---------------------------------------------------------------------------

@interface OsuiSwitchTarget : NSObject
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h state:(NSInteger)s;
-(void)fire:(id)sender;

// The state the control held before the last reported change. Kept as a
// property so a programmatic write can update it without firing an event.
@property(nonatomic) NSInteger lastState;
@end

@implementation OsuiSwitchTarget

-(instancetype)initWithHandle:(jlong)h state:(NSInteger)s {
  if (self = [super init]) {
    self->handle = h;
    self.lastState = s;
  }
  return self;
}

// AppKit calls this when the user toggles the switch.
-(void)fire:(id)sender {
  (void)sender;
  NSSwitch *sw = (NSSwitch *)(intptr_t)self->handle;
  if (!sw) return;
  NSInteger current = [sw state];
  NSInteger previous = self.lastState;
  self.lastState = current;
  osui_fire_toggle(
      self->handle,
      osui_jni_check_state(previous),
      osui_jni_check_state(current));
}

@end

// ---------------------------------------------------------------------------
// Toggle / switch button JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSwitchButtonCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSSwitch *sw = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      sw = [[NSSwitch alloc] initWithFrame:frame];
      [sw setState:NSControlStateValueOff];

      OsuiSwitchTarget *target = [[OsuiSwitchTarget alloc]
          initWithHandle:(jlong)(intptr_t)sw state:NSControlStateValueOff];
      [sw setTarget:target];
      [sw setAction:@selector(fire:)];

      osui_attach_view(parentView, sw);
    }
  });
  return (jlong)(intptr_t)sw;
}

// A programmatic write is silent, but the remembered state still has to follow
// the control or the next real toggle would report a stale "previous". An NSSwitch
// has no true mixed state: the SDK would keep a Mixed write as-is, but the
// control can only represent Off/On, so a Mixed write is settled as On — the
// ticked side — and the remembered state is re-synced to what the control now
// holds.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetState(JNIEnv *env, jobject thiz,
    jlong handle, jint state) {
  (void)thiz;
  osui_store_vm(env);
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return;
  osui_on_main(^{
    // Mixed (2) settles as On (1): a switch has no true mixed state.
    NSInteger nsState = (state == 2) ? NSControlStateValueOn : osui_ns_check_state(state);
    [sw setState:nsState];
    OsuiSwitchTarget *target = (OsuiSwitchTarget *)[sw target];
    if ([target isKindOfClass:[OsuiSwitchTarget class]]) {
      target.lastState = [sw state];
    }
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nSwitchButtonGetState(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  __block NSInteger st = NSControlStateValueOff;
  if (sw) {
    osui_on_main(^{ st = [sw state]; });
  }
  return (jint)osui_jni_check_state(st);
}

// The switch is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  (void)env;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return;
  osui_on_main(^{
    [sw setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSwitchButtonIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [sw isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return;
  osui_on_main(^{
    [sw setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSwitchButtonIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [sw isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return;
  osui_on_main(^{
    [sw setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (sw) {
    osui_on_main(^{ frame = [sw frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Toggle / switch button: Scala toggle callback registration
// ---------------------------------------------------------------------------
// Shares the check box's registration table and ToggleCallback contract: a
// switch reports the same ToggleEvent, so both route through the same dispatch.
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetStateChangedCallback(JNIEnv *env,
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
// Test helper: toggle a switch button as if the user clicked it.
//
// This flips the state and then sends the switch's real action to its real
// target — the same method AppKit sends when the user toggles it — so
// registration and dispatch are genuinely exercised. The whole path is
// synchronous, so the caller observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSwitchButtonToggle(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiSwitchTarget *target = (OsuiSwitchTarget *)[sw target];
      if (![target isKindOfClass:[OsuiSwitchTarget class]]) return;
      NSInteger before = [sw state];
      // Off -> On, and anything else -> Off.
      NSInteger next = (before == NSControlStateValueOn)
                        ? NSControlStateValueOff
                        : NSControlStateValueOn;
      [sw setState:next];
      [target fire:sw];
    }
  });
}

