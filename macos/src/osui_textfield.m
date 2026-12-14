// Text field — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Text field (single-line editable input)
//
// An editable NSTextField. Text-change events arrive by observing
// NSControlTextDidChangeNotification for this specific control - which is what
// AppKit posts while the user types - so the Scala callback can be given both
// the old and the new value.
// ---------------------------------------------------------------------------

// ---------------------------------------------------------------------------
// Text field JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTextFieldCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  id parentView = (id)(intptr_t)parent;
  __block NSTextField *field = nil;
  __block OsuiTextTarget *target = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      field = [[NSTextField alloc] initWithFrame:frame];
      [field setStringValue:nsText];

      // Editable single-line input: this is what distinguishes a text field
      // from a label, so it gets a border and a background.
      [field setEditable:YES];
      [field setSelectable:YES];
      [field setBordered:YES];
      [field setBezeled:YES];
      [field setBezelStyle:NSTextFieldRoundedBezel];
      [field setDrawsBackground:YES];
      // An `NSTextField` built in code without a colour keeps the toolkit's
      // fixed default — a dark glyph that vanishes on a dark-mode surface.
      // `textColor` adapts: dark in light mode, light in dark mode.
      [field setTextColor:[NSColor textColor]];
      [field setMaximumNumberOfLines:1];
      [field setLineBreakMode:NSLineBreakByClipping];

      // Observe typing in this control so Scala sees the text change. The
      // observer is created here and intentionally kept (see OsuiTextTarget).
      target = [[OsuiTextTarget alloc]
          initWithHandle:(jlong)(intptr_t)field value:nsText];
      [[NSNotificationCenter defaultCenter]
          addObserver:target
             selector:@selector(controlTextDidChange:)
                 name:NSControlTextDidChangeNotification
               object:field];
      if (!g_textTargets) g_textTargets = [[NSMutableDictionary alloc] init];
      g_textTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)field]] = target;

      osui_attach_view(parentView, field);
    }
  });
  return (jlong)(intptr_t)field;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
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

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nTextFieldGetText(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (field) {
    osui_on_main(^{ t = [field stringValue]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextFieldIsEnabled(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [field isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextFieldIsVisible(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [field isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSTextField *field = (NSTextField *)(intptr_t)handle;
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

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetPlaceholder(JNIEnv *env, jobject thiz,
    jlong handle, jstring placeholder) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  NSString *nsText = osui_nsstring(env, placeholder, "");
  osui_on_main(^{
    [field setPlaceholderString:nsText];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nTextFieldGetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (field) {
    osui_on_main(^{ t = [field placeholderString]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetEditable(JNIEnv *env, jobject thiz,
    jlong handle, jboolean editable) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setEditable:(BOOL)editable];
    [field setSelectable:(BOOL)editable];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextFieldIsEditable(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL e = NO;
  osui_on_main(^{ e = [field isEditable]; });
  return (jboolean)e;
}

// ---------------------------------------------------------------------------
// Text field: Scala text-change callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetTextChangeCallback(JNIEnv *env,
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
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextFieldEdit(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  NSView *view = (NSView *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      NSTextField *field = (NSTextField *)view;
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

