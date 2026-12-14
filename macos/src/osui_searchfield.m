// Search field — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Search field (NSSearchField)
//
// A search field is a text field whose distinctive behaviour is the submit: the
// user types a query and submits it (presses Return). It is still an ordinary
// NSControl (an NSSearchField, an NSTextField subclass), so the text field
// machinery applies unchanged for the text change: the same
// NSControlTextDidChangeNotification observation and the same OsuiTextTarget
// observer. On top of that, the search field's action target reports the
// submit: AppKit sends its action when the user presses Return, and the target
// fires the Scala action callback — the same ActionCallback contract and
// dispatch the button uses.
//
// The target below therefore plays two roles: it is the text-change observer
// (inherited from OsuiTextTarget) AND the control's action target (its fire:
// method). Both route through their own established dispatch, keyed by this
// field's native handle, so events cannot cross between fields.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiTextTarget), so it outlives the
// field it observes.
// ---------------------------------------------------------------------------

@interface OsuiSearchTarget : OsuiTextTarget
-(void)fire:(id)sender;
@end

@implementation OsuiSearchTarget

// AppKit calls this when the user submits the search (presses Return). It fires
// the Scala action callback registered for this field — the same dispatch the
// button's click uses.
-(void)fire:(id)sender {
  (void)sender;
  osui_fire_click(self->handle);
}

@end

// ---------------------------------------------------------------------------
// Search field JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSearchFieldCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSSearchField *field = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      field = [[NSSearchField alloc] initWithFrame:frame];
      // A search field starts empty.
      [field setStringValue:@""];
      // An `NSTextField` subclass built in code without a colour keeps the
      // toolkit's fixed default — a dark glyph that vanishes on a dark-mode
      // surface. `textColor` adapts: dark in light mode, light in dark mode.
      [field setTextColor:[NSColor textColor]];

      OsuiSearchTarget *target = [[OsuiSearchTarget alloc]
          initWithHandle:(jlong)(intptr_t)field value:@""];
      // Observe typing in this control so Scala sees the text change.
      [[NSNotificationCenter defaultCenter]
          addObserver:target
             selector:@selector(controlTextDidChange:)
                 name:NSControlTextDidChangeNotification
               object:field];
      // The search field's action fires when the user submits (presses Return).
      [field setTarget:target];
      [field setAction:@selector(fire:)];

      if (!g_textTargets) g_textTargets = [[NSMutableDictionary alloc] init];
      g_textTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)field]] = target;

      osui_attach_view(parentView, field);
    }
  });
  return (jlong)(intptr_t)field;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [field setStringValue:nsText];
    // A programmatic write is not a user edit, but the remembered value still
    // has to follow the control or the next edit would report a stale "old".
    OsuiTextTarget *t = g_textTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)field]];
    if ([t isKindOfClass:[OsuiTextTarget class]]) {
      [(OsuiTextTarget *)t setLastValue:nsText];
    }
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nSearchFieldGetText(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (field) {
    osui_on_main(^{ t = [field stringValue]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle, jstring placeholder) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  NSString *nsText = osui_nsstring(env, placeholder, "");
  osui_on_main(^{
    [field setPlaceholderString:nsText];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nSearchFieldGetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (field) {
    osui_on_main(^{ t = [field placeholderString]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetEditable(JNIEnv *env,
    jobject thiz, jlong handle, jboolean editable) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setEditable:(BOOL)editable];
    [field setSelectable:(BOOL)editable];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSearchFieldIsEditable(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL e = NO;
  osui_on_main(^{ e = [field isEditable]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSearchFieldIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [field isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSearchFieldIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [field isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (field) {
    osui_on_main(^{ frame = [field frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Search field: Scala text-change callback registration
// ---------------------------------------------------------------------------
// Shares the text field's registration table and TextChangeCallback contract: a
// search field reports the same ValueChangeEvent, so both route through the same
// dispatch. At most one registration per native handle; a NULL callback removes
// it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetTextChangeCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_textCount; i++) {
    if (g_texts[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
      if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
      if (slot != g_textCount - 1) g_texts[slot] = g_texts[g_textCount - 1];
      memset(&g_texts[g_textCount - 1], 0, sizeof(OsuiTextReg));
      g_textCount--;
    }
  } else {
    if (slot < 0) {
      if (g_textCount == g_textCap) {
        int newCap = g_textCap ? g_textCap * 2 : 16;
        OsuiTextReg *grown = (OsuiTextReg *)realloc(g_texts,
            (size_t)newCap * sizeof(OsuiTextReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_texts   = grown;
        g_textCap = newCap;
      }
      slot = g_textCount++;
      memset(&g_texts[slot], 0, sizeof(OsuiTextReg));
    }
    if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
    if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
    g_texts[slot].handle   = handle;
    g_texts[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_texts[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: replace the field's contents and report it as a user edit.
//
// Typing into a field requires a live event loop and a keyboard focus, which
// the synchronous JNI tests do not have. This drives the same Scala callback
// the real typing path reaches, with the same old/new values, so the
// registration and dispatch logic is genuinely exercised.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSearchFieldEdit(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  NSView *view = (NSView *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      NSSearchField *field = (NSSearchField *)view;
      if (!field) return;
      OsuiTextTarget *target = g_textTargets[[NSNumber numberWithLongLong:handle]];
      // The `lastValue` setter below releases the value it replaces, so
      // `previous` must not be a bare pointer to the ivar: keep a reference
      // that survives for the duration of the fire (the same rule the typing
      // observers follow), or `previous` dangles and
      // osui_fire_text_change would message freed memory.
      NSString *previous = (target && target.lastValue)
          ? [[target.lastValue copy] autorelease] : @"";
      [field setStringValue:nsText];
      if (target) target.lastValue = nsText;
      osui_fire_text_change((jlong)(intptr_t)field, previous, nsText);
    }
  });
}

// ---------------------------------------------------------------------------
// Test helper: submit the field as if the user pressed Return.
//
// This sends the field's real action to its real target — the same method
// AppKit sends when the user submits — so the registration and dispatch are
// genuinely exercised. The whole path is synchronous, so the caller observes
// the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSearchFieldSearch(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      NSSearchField *field = (NSSearchField *)(intptr_t)handle;
      if (!field) return;
      OsuiSearchTarget *target =
          (OsuiSearchTarget *)g_textTargets[[NSNumber numberWithLongLong:handle]];
      if (![target isKindOfClass:[OsuiSearchTarget class]]) return;
      [target fire:field];
    }
  });
}
