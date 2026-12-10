// Keyboard events — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Keyboard component (a focusable NSControl that reports key down/up)
//
// AppKit routes key events to the window's first responder. A keyboard
// component is an NSControl subclass that accepts first-responder status and
// overrides keyDown:/keyUp: to report every key press and release. The base is
// NSControl (not a bare NSView) so the enabled switch is the control's own,
// like every other widget here. A keyboard has no text of its own — it is a
// focus target, not a display — so there is no title machinery and `text` is
// always empty in Scala.
//
// A probe-verified behaviour shapes the simulate path: keyDown:/keyUp: are
// plain methods — invoking one directly with a synthesised NSEvent fires the
// handler synchronously, with no run loop and no key window (AppKit's real
// event routing to the first responder does not settle headlessly). The
// simulate helpers therefore synthesise an NSEvent and invoke the handler
// directly, exercising the real handler rather than bypassing it.
//
// The modifiers ride as the osui.common.KeyModifiers bitmask: this module maps
// the toolkit's NSEventModifierFlags onto those bits on the way out (and back
// onto NSEventModifierFlags when synthesising), so a shortcut check reads the
// same on every platform. The bits are kept in lockstep with the Scala
// constants below.
// ---------------------------------------------------------------------------

// Modifier bits, kept in lockstep with osui.common.KeyModifiers.
#define OSUI_KEY_SHIFT   1
#define OSUI_KEY_CONTROL 2
#define OSUI_KEY_ALT     4
#define OSUI_KEY_META    8

// osui.common.KeyModifiers bits -> NSEventModifierFlags (for synthesising).
static NSEventModifierFlags osui_cocoa_modifiers(jint mods) {
  NSEventModifierFlags f = 0;
  if (mods & OSUI_KEY_SHIFT)   f |= NSEventModifierFlagShift;
  if (mods & OSUI_KEY_CONTROL) f |= NSEventModifierFlagControl;
  if (mods & OSUI_KEY_ALT)     f |= NSEventModifierFlagOption;
  if (mods & OSUI_KEY_META)    f |= NSEventModifierFlagCommand;
  return f;
}

// NSEventModifierFlags -> osui.common.KeyModifiers bits (for reporting).
static jint osui_key_modifiers(NSEventModifierFlags flags) {
  jint m = 0;
  if (flags & NSEventModifierFlagShift)   m |= OSUI_KEY_SHIFT;
  if (flags & NSEventModifierFlagControl) m |= OSUI_KEY_CONTROL;
  if (flags & NSEventModifierFlagOption)  m |= OSUI_KEY_ALT;
  if (flags & NSEventModifierFlagCommand) m |= OSUI_KEY_META;
  return m;
}

@interface OsuiKeyView : NSControl
@end

@implementation OsuiKeyView

// The component may take keyboard focus — it is a key-event target.
- (BOOL)acceptsFirstResponder { return YES; }
- (BOOL)becomeFirstResponder  { return YES; }

// Report a key press. The handle IS the view pointer (like every other
// widget's native handle), so this is a cast, not a lookup. The character,
// keycode and modifier flags are read off the event; only the four modifier
// bits the bridge models are reported (the rest of the flags are ignored).
- (void)keyDown:(NSEvent *)event {
  jlong handle = (jlong)(intptr_t)self;
  NSString *chars = [event characters] ?: @"";
  osui_fire_key(handle, chars, (jint)[event keyCode],
      osui_key_modifiers([event modifierFlags]), JNI_TRUE);
  [super keyDown:event];
}

// Report a key release, exactly like the press above.
- (void)keyUp:(NSEvent *)event {
  jlong handle = (jlong)(intptr_t)self;
  NSString *chars = [event characters] ?: @"";
  osui_fire_key(handle, chars, (jint)[event keyCode],
      osui_key_modifiers([event modifierFlags]), JNI_FALSE);
  [super keyUp:event];
}

@end

// ---------------------------------------------------------------------------
// Keyboard JNI functions
// ---------------------------------------------------------------------------

// Creates the keyboard component and attaches it to its parent. The component
// starts with no listeners; a key callback is registered right after creation
// (which is also how a later replacement arrives).
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nKeyboardCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiKeyView *view = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      view = [[OsuiKeyView alloc] initWithFrame:frame];

      // The keyboard is attached directly (it IS the focus target), so
      // geometry and visibility apply to it itself.
      osui_attach_view(parentView, view);
    }
  });
  return (jlong)(intptr_t)view;
}

// The keyboard is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nKeyboardSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return;
  osui_on_main(^{
    [control setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nKeyboardIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [control isEnabled]; });
  return (jboolean)e;
}

// Visibility and geometry apply to the keyboard itself (it is attached directly).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nKeyboardSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nKeyboardIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [view isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nKeyboardSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nKeyboardGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSView *view = (NSView *)(intptr_t)handle;
  if (view) {
    osui_on_main(^{ frame = [view frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Keyboard: Scala key callback registration
// ---------------------------------------------------------------------------
// Owns its own registration table and KeyCallback contract: a key is neither a
// click nor a value change, so it routes through its own dispatch. At most one
// registration per native handle; a NULL callback removes it. The one callback
// carries both directions — the fire dispatcher picks the down or the up
// method from the event's direction.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nKeyboardSetKeyCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_keyCount; i++) {
    if (g_keys[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_keys[slot].callback) (*env)->DeleteGlobalRef(env, g_keys[slot].callback);
      if (g_keys[slot].cls)      (*env)->DeleteGlobalRef(env, g_keys[slot].cls);
      if (slot != g_keyCount - 1) g_keys[slot] = g_keys[g_keyCount - 1];
      memset(&g_keys[g_keyCount - 1], 0, sizeof(OsuiKeyReg));
      g_keyCount--;
    }
  } else {
    if (slot < 0) {
      if (g_keyCount == g_keyCap) {
        int newCap = g_keyCap ? g_keyCap * 2 : 16;
        OsuiKeyReg *grown = (OsuiKeyReg *)realloc(g_keys,
            (size_t)newCap * sizeof(OsuiKeyReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_keys    = grown;
        g_keyCap  = newCap;
      }
      slot = g_keyCount++;
      memset(&g_keys[slot], 0, sizeof(OsuiKeyReg));
    }
    if (g_keys[slot].callback) (*env)->DeleteGlobalRef(env, g_keys[slot].callback);
    if (g_keys[slot].cls)      (*env)->DeleteGlobalRef(env, g_keys[slot].cls);
    g_keys[slot].handle   = handle;
    g_keys[slot].callback = (*env)->NewGlobalRef(env, callback);
    // Remember the runtime class so method lookup is never ambiguous.
    g_keys[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helpers: press / release a key as if the user did.
// ---------------------------------------------------------------------------
// Each synthesises a real NSEvent and invokes the view's keyDown:/keyUp:
// directly (probe-verified: the handler fires synchronously with no run loop
// and no key window), so the real handler — extraction and dispatch included —
// is exercised rather than bypassed. The modifiers arrive as
// osui.common.KeyModifiers bits and are mapped back onto NSEventModifierFlags
// for the synthesised event; the handler maps them back on the way out, so the
// bits round-trip.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateKeyDown(JNIEnv *env, jobject thiz,
    jlong handle, jstring key, jint keyCode, jint modifiers) {
  (void)thiz;
  OsuiKeyView *view = (OsuiKeyView *)(intptr_t)handle;
  if (!view) return;
  NSString *nsKey = osui_nsstring(env, key, "");
  NSEventModifierFlags cocoaMods = osui_cocoa_modifiers(modifiers);
  osui_on_main(^{
    @autoreleasepool {
      NSEvent *event = [NSEvent keyEventWithType:NSEventTypeKeyDown
                                        location:NSMakePoint(0, 0)
                                   modifierFlags:cocoaMods
                                       timestamp:[NSDate timeIntervalSinceReferenceDate]
                                    windowNumber:0
                                          context:nil
                                       characters:nsKey
                        charactersIgnoringModifiers:nsKey
                                        isARepeat:NO
                                           keyCode:(unsigned short)keyCode];
      [view keyDown:event];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateKeyUp(JNIEnv *env, jobject thiz,
    jlong handle, jstring key, jint keyCode, jint modifiers) {
  (void)thiz;
  OsuiKeyView *view = (OsuiKeyView *)(intptr_t)handle;
  if (!view) return;
  NSString *nsKey = osui_nsstring(env, key, "");
  NSEventModifierFlags cocoaMods = osui_cocoa_modifiers(modifiers);
  osui_on_main(^{
    @autoreleasepool {
      NSEvent *event = [NSEvent keyEventWithType:NSEventTypeKeyUp
                                        location:NSMakePoint(0, 0)
                                   modifierFlags:cocoaMods
                                       timestamp:[NSDate timeIntervalSinceReferenceDate]
                                    windowNumber:0
                                          context:nil
                                       characters:nsKey
                        charactersIgnoringModifiers:nsKey
                                        isARepeat:NO
                                           keyCode:(unsigned short)keyCode];
      [view keyUp:event];
    }
  });
}