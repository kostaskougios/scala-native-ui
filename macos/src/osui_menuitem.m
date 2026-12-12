// Menu items — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.
//
// A menu's dropdown is the submenu of the top-level NSMenuItem it carries: the
// handle a Menu holds is that top-level item, and nMenuAddItem /
// nMenuAddSeparator / nMenuAddCheckItem / nMenuAddRadioItem each append a new
// NSMenuItem to that submenu. nMenuRemoveItem takes one back out.
//
// Two action targets serve the items:
//   - OsuiMenuItemTarget (plain items) fires the activation (click) event.
//   - OsuiMenuStateTarget (check and radio items) remembers the state the item
//     held before the last reported change and fires the toggle event; a radio
//     item selects (state On, never toggles back off) where a check item flips
//     between Off and On. Both also fire the activation event, because
//     activating a check / radio menu item sends its action as well as moving
//     its state — the same pair AppKit reports.
//
// AppKit does not auto-toggle an NSMenuItem's state when it is clicked (an
// NSMenuItem is not an NSControl), so the state target flips / selects the
// state itself rather than reading back a state AppKit changed.
//
// Lifetime: the items, any submenu created here and the targets are created
// with alloc/init and deliberately never released (this module is compiled
// without ARC), so they outlive the Scala wrappers that serve them.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Plain menu item action target
// ---------------------------------------------------------------------------
@interface OsuiMenuItemTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;
- (void)fire:(id)sender;
@end

@implementation OsuiMenuItemTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) { self->handle = h; }
  return self;
}

// AppKit calls this when the user activates the item.
- (void)fire:(id)sender {
  (void)sender;
  osui_fire_click(self->handle);
}

@end

// ---------------------------------------------------------------------------
// Check / radio menu item state target
// ---------------------------------------------------------------------------
@interface OsuiMenuStateTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h state:(NSInteger)s isRadio:(BOOL)radio;
- (void)fire:(id)sender;

// The state the item held before the last reported change. Kept as a property
// so a programmatic write can update it without firing an event.
@property(nonatomic) NSInteger lastState;
// Whether this item is a radio item (selects) rather than a check item
// (flips).
@property(nonatomic) BOOL isRadio;
@end

@implementation OsuiMenuStateTarget

- (instancetype)initWithHandle:(jlong)h state:(NSInteger)s isRadio:(BOOL)radio {
  if (self = [super init]) {
    self->handle = h;
    self.lastState = s;
    self.isRadio = radio;
  }
  return self;
}

// AppKit calls this when the user activates the item.
- (void)fire:(id)sender {
  (void)sender;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)self->handle;
  if (!item) return;
  @autoreleasepool {
    NSInteger previous = self.lastState;
    NSInteger current;
    if (self.isRadio) {
      // Radio: activating selects the item (On); it never toggles back off.
      current = NSControlStateValueOn;
    } else {
      // Check: activating flips the state.
      current = (previous == NSControlStateValueOn)
                  ? NSControlStateValueOff
                  : NSControlStateValueOn;
    }
    [item setState:current];
    self.lastState = current;
    osui_fire_toggle(
        self->handle,
        osui_jni_check_state(previous),
        osui_jni_check_state(current));
    osui_fire_click(self->handle);
  }
}

@end

// ---------------------------------------------------------------------------
// Menu item JNI functions
// ---------------------------------------------------------------------------
// Each add function appends a new NSMenuItem to the menu's submenu (creating a
// submenu if the menu somehow lacks one) and returns the item's handle.

// Append a plain menu item named `title`.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuAddItem(JNIEnv *env, jobject thiz,
    jlong menu, jstring title) {
  (void)thiz;
  osui_store_vm(env);
  NSMenuItem *parent = (NSMenuItem *)(intptr_t)menu;
  if (!parent) return 0;
  NSString *nsTitle = osui_nsstring(env, title, "");
  __block NSMenuItem *item = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSMenu *sub = [parent submenu];
      if (!sub) {
        sub = [[NSMenu alloc] init];
        [parent setSubmenu:sub];
      }
      item = [[NSMenuItem alloc] init];
      [item setTitle:nsTitle];
      OsuiMenuItemTarget *target =
          [[OsuiMenuItemTarget alloc] initWithHandle:(jlong)(intptr_t)item];
      [item setTarget:target];
      [item setAction:@selector(fire:)];
      [sub addItem:item];
    }
  });
  return (jlong)(intptr_t)item;
}

// Append a separator line to the menu. The separator is an autoreleased
// NSMenuItem; adding it to the submenu retains it, so its handle stays valid.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuAddSeparator(JNIEnv *env, jobject thiz,
    jlong menu) {
  (void)env;
  (void)thiz;
  NSMenuItem *parent = (NSMenuItem *)(intptr_t)menu;
  if (!parent) return 0;
  __block NSMenuItem *sep = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSMenu *sub = [parent submenu];
      if (!sub) {
        sub = [[NSMenu alloc] init];
        [parent setSubmenu:sub];
      }
      sep = [NSMenuItem separatorItem];
      [sub addItem:sep];
    }
  });
  return (jlong)(intptr_t)sep;
}

// Append a tickable check item named `title` with the given initial state.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuAddCheckItem(JNIEnv *env, jobject thiz,
    jlong menu, jstring title, jboolean checked) {
  (void)thiz;
  osui_store_vm(env);
  NSMenuItem *parent = (NSMenuItem *)(intptr_t)menu;
  if (!parent) return 0;
  NSString *nsTitle = osui_nsstring(env, title, "");
  __block NSMenuItem *item = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSMenu *sub = [parent submenu];
      if (!sub) {
        sub = [[NSMenu alloc] init];
        [parent setSubmenu:sub];
      }
      item = [[NSMenuItem alloc] init];
      [item setTitle:nsTitle];
      NSInteger state = checked ? NSControlStateValueOn : NSControlStateValueOff;
      [item setState:state];
      OsuiMenuStateTarget *target = [[OsuiMenuStateTarget alloc]
          initWithHandle:(jlong)(intptr_t)item state:state isRadio:NO];
      [item setTarget:target];
      [item setAction:@selector(fire:)];
      [sub addItem:item];
    }
  });
  return (jlong)(intptr_t)item;
}

// Append a radio item named `title` with the given initial selection. A radio
// item is a check item that selects rather than flips; the group's exclusivity
// is enforced on the Scala side, so the native side only carries the state.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuAddRadioItem(JNIEnv *env, jobject thiz,
    jlong menu, jstring title, jboolean selected) {
  (void)thiz;
  osui_store_vm(env);
  NSMenuItem *parent = (NSMenuItem *)(intptr_t)menu;
  if (!parent) return 0;
  NSString *nsTitle = osui_nsstring(env, title, "");
  __block NSMenuItem *item = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSMenu *sub = [parent submenu];
      if (!sub) {
        sub = [[NSMenu alloc] init];
        [parent setSubmenu:sub];
      }
      item = [[NSMenuItem alloc] init];
      [item setTitle:nsTitle];
      NSInteger state = selected ? NSControlStateValueOn : NSControlStateValueOff;
      [item setState:state];
      OsuiMenuStateTarget *target = [[OsuiMenuStateTarget alloc]
          initWithHandle:(jlong)(intptr_t)item state:state isRadio:YES];
      [item setTarget:target];
      [item setAction:@selector(fire:)];
      [sub addItem:item];
    }
  });
  return (jlong)(intptr_t)item;
}

// Remove an item from the menu's submenu. A item the menu does not hold is left
// alone (removeItem: is a no-op for an absent item).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuRemoveItem(JNIEnv *env, jobject thiz,
    jlong menu, jlong item) {
  (void)env;
  (void)thiz;
  NSMenuItem *parent = (NSMenuItem *)(intptr_t)menu;
  NSMenuItem *child = (NSMenuItem *)(intptr_t)item;
  if (!parent || !child) return;
  osui_on_main(^{
    NSMenu *sub = [parent submenu];
    if (sub) {
      [sub removeItem:child];
    }
  });
}

// The number of items the menu's submenu currently holds.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nMenuGetItemCount(JNIEnv *env, jobject thiz,
    jlong menu) {
  (void)env;
  (void)thiz;
  NSMenuItem *parent = (NSMenuItem *)(intptr_t)menu;
  if (!parent) return 0;
  __block jint count = 0;
  osui_on_main(^{
    NSMenu *sub = [parent submenu];
    count = sub ? (jint)[sub numberOfItems] : 0;
  });
  return count;
}

// A menu item's title. Same read-write copy pattern as the top-level menu's
// title: the getter hands back the item's own ivar — alive for as long as the
// (never-released) item.
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nMenuItemGetTitle(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  __block NSString *t = @"";
  if (item) {
    osui_on_main(^{ t = [item title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuItemSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  (void)thiz;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  if (!item) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [item setTitle:nsTitle];
  });
}

// A check / radio item's tick state. The state is a plain NSControlStateValue
// read back across the main queue like every other property here.
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nMenuItemGetChecked(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  __block BOOL on = NO;
  if (item) {
    osui_on_main(^{ on = ([item state] == NSControlStateValueOn); });
  }
  return (jboolean)on;
}

// Set a check / radio item's tick state. A programmatic write is silent: it
// moves the state and keeps the target's remembered state in step, but fires no
// event — only a user-driven toggle reports one.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuItemSetChecked(JNIEnv *env, jobject thiz,
    jlong handle, jboolean checked) {
  (void)thiz;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  if (!item) return;
  osui_on_main(^{
    @autoreleasepool {
      NSInteger state = checked ? NSControlStateValueOn : NSControlStateValueOff;
      [item setState:state];
      OsuiMenuStateTarget *target = (OsuiMenuStateTarget *)[item target];
      if ([target isKindOfClass:[OsuiMenuStateTarget class]]) {
        target.lastState = state;
      }
    }
  });
}

// ---------------------------------------------------------------------------
// Menu item: standard editing actions & key equivalents
// ---------------------------------------------------------------------------
// A standard action item carries no action target of its own: its action is
// one of AppKit's responder-chain editing selectors, with a nil target so the
// action routes to the window's first responder — the standard AppKit wiring
// for editing commands, which also drives the item's automatic enabling (the
// item lights up exactly when the focused widget can carry out the command).

// The editing selector a standard action name stands for, or NULL when the
// name is not one of the recognized ones.
static SEL osui_standard_action(NSString *name) {
  if ([name isEqualToString:@"undo"])      return @selector(undo:);
  if ([name isEqualToString:@"redo"])      return @selector(redo:);
  if ([name isEqualToString:@"cut"])       return @selector(cut:);
  if ([name isEqualToString:@"copy"])      return @selector(copy:);
  if ([name isEqualToString:@"paste"])     return @selector(paste:);
  if ([name isEqualToString:@"selectAll"]) return @selector(selectAll:);
  return NULL;
}

// The standard action name a selector stands for, or "" when the item carries
// no recognized standard action.
static NSString *osui_action_name(SEL sel) {
  if (sel == @selector(undo:))      return @"undo";
  if (sel == @selector(redo:))      return @"redo";
  if (sel == @selector(cut:))       return @"cut";
  if (sel == @selector(copy:))      return @"copy";
  if (sel == @selector(paste:))     return @"paste";
  if (sel == @selector(selectAll:)) return @"selectAll";
  return @"";
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuItemSetStandardAction(JNIEnv *env,
    jobject thiz, jlong handle, jstring action) {
  (void)thiz;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  if (!item) return;
  NSString *nsAction = osui_nsstring(env, action, "");
  osui_on_main(^{
    SEL sel = osui_standard_action(nsAction);
    if (!sel) return;   // unrecognized name: the item is left unchanged
    [item setTarget:nil];
    [item setAction:sel];
  });
}

// The item's standard action name, or "" when it carries none. For tests: the
// mapping is the only thing a headless suite can observe — the responder-chain
// routing itself needs a live event loop and a focused widget.
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nMenuItemGetActionName(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  __block NSString *name = @"";
  if (item) {
    osui_on_main(^{ name = osui_action_name([item action]); });
  }
  if (!name) name = @"";
  return (*env)->NewStringUTF(env, [name UTF8String]);
}

// Set the item's keyboard shortcut: the characters typed with the modifiers
// held (an osui.common.KeyModifiers bitmask, mapped onto the toolkit's flags
// by the shared helper). An empty `chars` removes the shortcut.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuItemSetKeyEquivalent(JNIEnv *env,
    jobject thiz, jlong handle, jstring chars, jint modifiers) {
  (void)thiz;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  if (!item) return;
  NSString *nsChars = osui_nsstring(env, chars, "");
  osui_on_main(^{
    [item setKeyEquivalent:nsChars];
    [item setKeyEquivalentModifierMask:osui_cocoa_modifiers(modifiers)];
  });
}

// ---------------------------------------------------------------------------
// Menu item: Scala toggle callback registration
// ---------------------------------------------------------------------------
// Shares the check box's registration table and ToggleCallback contract: a
// check / radio menu item reports the same ToggleEvent, so both route through
// the same dispatch. At most one registration per native handle; a NULL
// callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuItemSetStateChangedCallback(JNIEnv *env,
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
// Test helper: toggle a check menu item as if the user clicked it.
//
// Mirrors the check box's simulate helper: flip the state and route the change
// through the same Scala callback the real toggle reaches. The action target
// keeps its own `lastState`, so it is looked up and updated here too —
// otherwise the next real click would report a stale "previous" state.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMenuToggle(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  if (!item) return;

  __block jint previous = 0;
  __block jint current = 0;
  osui_on_main(^{
    @autoreleasepool {
      OsuiMenuStateTarget *target = (OsuiMenuStateTarget *)[item target];
      NSInteger before = [item state];
      // Off -> On, and anything else -> Off.
      NSInteger next = (before == NSControlStateValueOn)
                        ? NSControlStateValueOff
                        : NSControlStateValueOn;
      [item setState:next];
      // Keep the remembered state in step with the control.
      if ([target isKindOfClass:[OsuiMenuStateTarget class]]) {
        target.lastState = next;
      }
      previous = osui_jni_check_state(before);
      current  = osui_jni_check_state(next);
    }
  });

  osui_fire_toggle(handle, previous, current);
  osui_fire_click(handle);
}

// ---------------------------------------------------------------------------
// Test helper: select a radio menu item as if the user clicked it.
//
// Unlike the check item's helper, this runs inside the main-queue dispatch —
// the radio group's reconcile hook calls JNI back, and running it on the main
// thread lets those calls run inline rather than re-entering the queue. A radio
// item selects (state On) rather than flipping; the group's exclusivity is
// enforced on the Scala side once this event lands.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMenuSelect(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  if (!item) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiMenuStateTarget *target = (OsuiMenuStateTarget *)[item target];
      NSInteger previous = [item state];
      // Radio: selecting sets the state to On (never toggles back off).
      NSInteger next = NSControlStateValueOn;
      [item setState:next];
      // Keep the remembered state in step with the control.
      if ([target isKindOfClass:[OsuiMenuStateTarget class]]) {
        target.lastState = next;
      }
      osui_fire_toggle(handle, osui_jni_check_state(previous), osui_jni_check_state(next));
      osui_fire_click(handle);
    }
  });
}