// Label — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Label (static text)
//
// An NSTextField switched into label mode: not editable, not selectable,
// borderless, no background and no bezel, so it renders as plain static text
// rather than a control.
// ---------------------------------------------------------------------------
// `maxLines`: 1 = a single clipped line, n > 1 = word-wrapped and clipped at
// n lines, 0 = unlimited (word-wrapped onto as many lines as needed).
//
// AppKit clamps `setMaximumNumberOfLines:0` up to 1, so "unlimited" has to be
// expressed with `NSNotFound`, which is what `maximumNumberOfLines` then
// reports back.
static void osui_label_apply_lines(NSTextField *lbl, jint maxLines) {
  if (!lbl) return;
  if (maxLines <= 0) {
    [lbl setMaximumNumberOfLines:NSNotFound];
    [lbl setLineBreakMode:NSLineBreakByWordWrapping];
  } else if (maxLines == 1) {
    [lbl setMaximumNumberOfLines:1];
    [lbl setLineBreakMode:NSLineBreakByClipping];
  } else {
    [lbl setMaximumNumberOfLines:(NSInteger)maxLines];
    [lbl setLineBreakMode:NSLineBreakByWordWrapping];
  }
}

JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nLabelCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h, jint alignment) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  id parentView = (id)(intptr_t)parent;
  __block NSTextField *lbl = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      lbl = [[NSTextField alloc] initWithFrame:frame];
      [lbl setStringValue:nsText];

      // Static-text appearance: never behave like an editable control.
      [lbl setEditable:NO];
      [lbl setSelectable:NO];
      [lbl setBordered:NO];
      [lbl setBezeled:NO];
      [lbl setDrawsBackground:NO];
      // An `NSTextField` built in code without a colour keeps the toolkit's
      // fixed default — a dark glyph that vanishes on a dark-mode surface.
      // `labelColor` adapts: dark in light mode, light in dark mode.
      [lbl setTextColor:[NSColor labelColor]];

      [lbl setAlignment:osui_ns_text_alignment(alignment)];
      // Default to a single-line label; callers widen it via setMaxLines.
      osui_label_apply_lines(lbl, 1);

      osui_attach_view(parentView, lbl);
    }
  });
  return (jlong)(intptr_t)lbl;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [lbl setStringValue:nsText];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nLabelGetText(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (lbl) {
    osui_on_main(^{ t = [lbl stringValue]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  osui_on_main(^{
    [lbl setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nLabelIsEnabled(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [lbl isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  osui_on_main(^{
    [lbl setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nLabelIsVisible(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [lbl isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  osui_on_main(^{
    [lbl setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (lbl) {
    osui_on_main(^{ frame = [lbl frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetAlignment(JNIEnv *env, jobject thiz,
    jlong handle, jint alignment) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  osui_on_main(^{
    [lbl setAlignment:osui_ns_text_alignment(alignment)];
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nLabelGetAlignment(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  __block NSTextAlignment a = NSTextAlignmentLeft;
  if (lbl) {
    osui_on_main(^{ a = [lbl alignment]; });
  }
  return (jint)osui_jni_text_alignment(a);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetMaxLines(JNIEnv *env, jobject thiz,
    jlong handle, jint maxLines) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  osui_on_main(^{
    osui_label_apply_lines(lbl, maxLines);
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nLabelGetMaxLines(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  __block NSInteger n = 1;
  if (lbl) {
    osui_on_main(^{ n = [lbl maximumNumberOfLines]; });
  }
  // AppKit reports NSNotFound for "unlimited"; normalise that to 0.
  if (n == (NSInteger)NSNotFound || n < 0) n = 0;
  return (jint)n;
}

