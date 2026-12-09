// Radio button and radio group — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Radio button group
//
// An NSButton in radio mode. AppKit groups radio buttons *natively*: buttons
// sharing a superview AND an action selector form one mutually exclusive
// group, and selecting one clears the others — even for a programmatic
// `setState:` (verified with a standalone probe on this SDK; the action's
// target is NOT part of the grouping key). Two groups hosted in the same
// window must therefore differ by selector, so every native group registers
// its own dynamically named action selector (`sel_registerName` +
// `class_addMethod`) on the shared target class. That gives every group
// unlimited, independent exclusivity without the native layer having to
// clear anything itself.
//
// Lifetime: the group is created with alloc/init and deliberately never
// released (this module is compiled without ARC, matching OsuiButtonTarget
// and OsuiCheckTarget), so it outlives its members.
// ---------------------------------------------------------------------------

@class OsuiRadioGroup;

// The action target of one radio button. AppKit calls the group's action
// selector on it when the user clicks the button; the shared handler
// (osui_handleFire:) is also reached through the dynamically added IMP.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiButtonTarget and
// OsuiCheckTarget), so it outlives the button it observes.
@interface OsuiRadioTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h state:(NSInteger)s;
- (void)osui_handleFire:(id)sender;

// The state the control held before the last reported change. Kept in step
// with the control by OsuiRadioGroup's syncMemberStates, because AppKit
// clears the other members silently.
@property(nonatomic) NSInteger lastState;
@property(nonatomic, retain) OsuiRadioGroup *group;
@end

@interface OsuiRadioGroup : NSObject

/// The superview every member button shares — half of AppKit's grouping key.
@property(nonatomic, retain) NSView *parent;
/// The action selector unique to this group — the other half of the key.
@property(nonatomic, assign) SEL action;
/// The member buttons, in creation order.
@property(nonatomic, retain) NSMutableArray *members;

- (instancetype)initWithParent:(NSView *)view action:(SEL)sel;
- (void)addMember:(NSButton *)button;
- (void)syncMemberStates;

@end

// The IMP installed for each group's dynamically registered action selector.
// Forwards to the target's shared handler; the method type "v@:@" is
// (void)self:(id)self _cmd:(SEL)_cmd sender:(id)sender.
static void osui_radio_fire_imp(id self, SEL _cmd, id sender) {
  OsuiRadioTarget *target = (OsuiRadioTarget *)self;
  [target osui_handleFire:sender];
}

// The fallback IMP, installed only if the real one could not be: a click on
// a group whose action is not implemented would raise, and a silent no-op
// cannot.
static void osui_radio_fire_noop(id self, SEL _cmd, id sender) {
  (void)self;
  (void)_cmd;
  (void)sender;
}

@implementation OsuiRadioTarget

- (instancetype)initWithHandle:(jlong)h state:(NSInteger)s {
  if (self = [super init]) {
    self->handle = h;
    self.lastState = s;
  }
  return self;
}

// Reached when the user clicks the button: the group's action selector is
// the button's action, and this handler is what it resolves to.
- (void)osui_handleFire:(id)sender {
  (void)sender;
  NSButton *button = (NSButton *)(intptr_t)self->handle;
  if (!button) return;
  @autoreleasepool {
    // The remembered pre-click state must be read BEFORE the group sync,
    // which overwrites every member's memory with the post-selection state.
    NSInteger previous = self.lastState;
    // AppKit has already cleared the group's other members by the time the
    // action is dispatched (probe-verified), so their targets' memories are
    // stale here; bring them back in step. Silent: a member cleared by the
    // group's exclusivity reports no event of its own — only the button the
    // user acted on does.
    [self.group syncMemberStates];
    NSInteger current = [button state];
    self.lastState = current;
    osui_fire_toggle(
        self->handle,
        osui_jni_check_state(previous),
        osui_jni_check_state(current));
  }
}

@end

@implementation OsuiRadioGroup

- (instancetype)initWithParent:(NSView *)view action:(SEL)sel {
  if (self = [super init]) {
    _parent = [view retain];
    _action = sel;
    _members = [[NSMutableArray alloc] init];
  }
  return self;
}

- (void)addMember:(NSButton *)button {
  if (button && [self.members indexOfObject:button] == NSNotFound) {
    [self.members addObject:button];
  }
}

// AppKit clears the group's other members silently when one is selected, so
// their targets' remembered state goes stale. This brings every member's
// memory back in step with the control. It never fires events.
- (void)syncMemberStates {
  for (NSButton *button in self.members) {
    OsuiRadioTarget *target = (OsuiRadioTarget *)[button target];
    if ([target isKindOfClass:[OsuiRadioTarget class]]) {
      target.lastState = [button state];
    }
  }
}

@end

// Registers a fresh action selector for one group and makes the shared
// target class implement it. The name is unique per process by construction,
// so no two groups ever share a selector. Must be called on the main thread
// (class mutation); group creation always is.
static SEL osui_radio_group_selector(void) {
  static int seq = 0;
  seq += 1;
  NSString *name = [NSString stringWithFormat:@"osuiRadioFire%08d:", seq];
  SEL action = sel_registerName([name UTF8String]);
  if ([OsuiRadioTarget instancesRespondToSelector:action]) return action;
  if (class_addMethod([OsuiRadioTarget class], action,
        (IMP)osui_radio_fire_imp, "v@:@")) {
    return action;
  }
  // The real handler could not be installed. Fall back to a silent no-op so
  // a click cannot crash; the group's buttons still carry state.
  if (class_addMethod([OsuiRadioTarget class], action,
        (IMP)osui_radio_fire_noop, "v@:@")) {
    return action;
  }
  return NULL;
}

// ---------------------------------------------------------------------------
// Radio group JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nRadioGroupCreate(JNIEnv *env, jobject thiz,
    jlong parent) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiRadioGroup *group = nil;
  osui_on_main(^{
    @autoreleasepool {
      if (!parentView) return;
      SEL action = osui_radio_group_selector();
      if (!action) return;
      // The members' superview is the parent container's view: every widget of
      // a container shares it (see osui_attach_view), and the grouping key
      // requires all members of a group to sit in the very same view. The
      // parent may be a window (its content view) or a panel / group box (the
      // view itself).
      NSView *container = osui_container_view(parentView);
      if (!container) return;
      group = [[OsuiRadioGroup alloc] initWithParent:container action:action];
    }
  });
  return (jlong)(intptr_t)group;
}

// ---------------------------------------------------------------------------
// Radio button JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nRadioButtonCreate(JNIEnv *env, jobject thiz,
    jlong group, jstring title, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsTitle = osui_nsstring(env, title, "Radio button");
  OsuiRadioGroup *radioGroup = (OsuiRadioGroup *)(intptr_t)group;
  __block NSButton *button = nil;
  osui_on_main(^{
    @autoreleasepool {
      if (!radioGroup) return;
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      button = [[NSButton alloc] initWithFrame:frame];
      [button setTitle:nsTitle];
      // Radio mode is what makes an NSButton render as a radio button.
      [button setButtonType:NSButtonTypeRadio];
      [button setState:NSControlStateValueOff];

      OsuiRadioTarget *target = [[OsuiRadioTarget alloc]
          initWithHandle:(jlong)(intptr_t)button state:NSControlStateValueOff];
      target.group = radioGroup;
      [button setTarget:target];
      // The group's own action selector: AppKit groups every button sharing
      // this superview and selector, and clears the others on selection.
      [button setAction:radioGroup.action];

      [radioGroup addMember:button];
      // Attached to the group's parent directly rather than through
      // osui_attach_view: the superview is the grouping key and must be
      // exactly the view every member shares.
      [radioGroup.parent addSubview:button];
    }
  });
  return (jlong)(intptr_t)button;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [button setTitle:nsTitle];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nRadioButtonGetTitle(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  __block NSString *t = @"";
  if (button) {
    osui_on_main(^{ t = [button title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

// Selecting a button natively clears the group's other members, even for a
// programmatic write (probe-verified); no callback fires, matching the
// check box's "programmatic writes stay silent" contract.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetSelected(JNIEnv *env, jobject thiz,
    jlong handle, jboolean selected) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    @autoreleasepool {
      [button setState:selected ? NSControlStateValueOn : NSControlStateValueOff];
      OsuiRadioTarget *target = (OsuiRadioTarget *)[button target];
      if ([target isKindOfClass:[OsuiRadioTarget class]] && target.group) {
        [target.group syncMemberStates];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRadioButtonIsSelected(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL on = NO;
  osui_on_main(^{ on = ([button state] == NSControlStateValueOn); });
  return (jboolean)on;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRadioButtonIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [button isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRadioButtonIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [button isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (button) {
    osui_on_main(^{ frame = [button frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Radio button: Scala toggle callback registration
// ---------------------------------------------------------------------------
// Shares the check box's registration table and ToggleCallback contract: a
// radio reports the same ToggleEvent, so both route through the same
// dispatch. At most one registration per native handle; a NULL callback
// removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetStateChangedCallback(JNIEnv *env,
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
// Test helper: click a radio button as if the user clicked it.
//
// Unlike the check box's simulate helper, this drives AppKit's own
// `performClick:` — the real click path — so the group's exclusivity, the
// action dispatch and the Scala callback all run for genuine, not merely
// reproduced (probe-verified to work without a live event loop). The action
// — and therefore the Scala callback — runs on the main thread inside the
// dispatch below; the caller observes the result once dispatch returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateRadioClick(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  osui_store_vm(env);
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    @autoreleasepool {
      [button performClick:nil];
    }
  });
}

