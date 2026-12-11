// Focus events — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Focus component (a focusable NSControl that reports focus gained / lost)
//
// AppKit reports keyboard focus through two plain responder hooks: a view is
// told it now owns focus by `becomeFirstResponder`, and told it no longer does
// by `resignFirstResponder`. A focus component is an NSControl subclass that
// accepts first-responder status and overrides both hooks to report every
// focus change. The base is NSControl (not a bare NSView) so the enabled
// switch is the control's own, like every other widget here. A focus component
// has no text of its own — it is a focus target, not a display — so there is
// no title machinery and `text` is always empty in Scala.
//
// A probe-verified behaviour shapes the simulate path: becomeFirstResponder /
// resignFirstResponder are plain methods — invoking one directly fires the
// override synchronously, with no run loop and no key window (AppKit's real
// first-responder assignment via makeFirstResponder: does not settle
// headlessly). The simulate helpers therefore invoke the hooks directly,
// exercising the real handler rather than bypassing it.
// ---------------------------------------------------------------------------

@interface OsuiFocusView : NSControl
@end

@implementation OsuiFocusView

// The component may take keyboard focus — that is the whole point of it.
- (BOOL)acceptsFirstResponder { return YES; }

// Report a focus gain. The handle IS the view pointer (like every other
// widget's native handle), so this is a cast, not a lookup. The hook is the
// real AppKit one: AppKit calls it when the component becomes the window's
// first responder, and the simulate helper calls it directly.
- (BOOL)becomeFirstResponder {
  jlong handle = (jlong)(intptr_t)self;
  BOOL ok = [super becomeFirstResponder];
  osui_fire_focus(handle, JNI_TRUE);
  return ok;
}

// Report a focus loss, exactly like the gain above: the hook is the real
// AppKit one, fired when the component stops being the first responder.
- (BOOL)resignFirstResponder {
  jlong handle = (jlong)(intptr_t)self;
  BOOL ok = [super resignFirstResponder];
  osui_fire_focus(handle, JNI_FALSE);
  return ok;
}

@end

// ---------------------------------------------------------------------------
// Focus JNI functions
// ---------------------------------------------------------------------------

// Creates the focus component and attaches it to its parent. The component
// starts with no listeners; a focus callback is registered right after
// creation (which is also how a later replacement arrives).
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFocusCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiFocusView *view = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      view = [[OsuiFocusView alloc] initWithFrame:frame];

      // The component is attached directly (it IS the focus target), so
      // geometry and visibility apply to it itself.
      osui_attach_view(parentView, view);
    }
  });
  return (jlong)(intptr_t)view;
}

// The component is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFocusSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return;
  osui_on_main(^{
    [control setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFocusIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [control isEnabled]; });
  return (jboolean)e;
}

// Visibility and geometry apply to the component itself (it is attached
// directly).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFocusSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFocusIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [view isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFocusSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFocusGetBounds(JNIEnv *env, jobject thiz,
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
// Focus: Scala focus callback registration
// ---------------------------------------------------------------------------
// Owns its own registration table and FocusCallback contract: a focus change
// is neither a click nor a value change, so it routes through its own
// dispatch. At most one registration per native handle; a NULL callback
// removes it. The one callback carries both directions — the fire dispatcher
// picks the gained or the lost method from the direction.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFocusSetFocusCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_focusCount; i++) {
    if (g_focuses[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_focuses[slot].callback) (*env)->DeleteGlobalRef(env, g_focuses[slot].callback);
      if (g_focuses[slot].cls)      (*env)->DeleteGlobalRef(env, g_focuses[slot].cls);
      if (slot != g_focusCount - 1) g_focuses[slot] = g_focuses[g_focusCount - 1];
      memset(&g_focuses[g_focusCount - 1], 0, sizeof(OsuiFocusReg));
      g_focusCount--;
    }
  } else {
    if (slot < 0) {
      if (g_focusCount == g_focusCap) {
        int newCap = g_focusCap ? g_focusCap * 2 : 16;
        OsuiFocusReg *grown = (OsuiFocusReg *)realloc(g_focuses,
            (size_t)newCap * sizeof(OsuiFocusReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_focuses    = grown;
        g_focusCap  = newCap;
      }
      slot = g_focusCount++;
      memset(&g_focuses[slot], 0, sizeof(OsuiFocusReg));
    }
    if (g_focuses[slot].callback) (*env)->DeleteGlobalRef(env, g_focuses[slot].callback);
    if (g_focuses[slot].cls)      (*env)->DeleteGlobalRef(env, g_focuses[slot].cls);
    g_focuses[slot].handle   = handle;
    g_focuses[slot].callback = (*env)->NewGlobalRef(env, callback);
    // Remember the runtime class so method lookup is never ambiguous.
    g_focuses[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helpers: gain / lose focus as if the user did.
// ---------------------------------------------------------------------------
// Each invokes the view's real AppKit focus hook directly (probe-verified: the
// hook fires synchronously with no run loop and no key window), so the real
// handler — dispatch included — is exercised rather than bypassed.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateFocusGained(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  OsuiFocusView *view = (OsuiFocusView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    @autoreleasepool {
      [view becomeFirstResponder];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateFocusLost(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  OsuiFocusView *view = (OsuiFocusView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    @autoreleasepool {
      [view resignFirstResponder];
    }
  });
}