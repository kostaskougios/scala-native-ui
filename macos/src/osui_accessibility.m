// Accessibility — part of the os-ui macOS native module.
//
// The accessibility label / role hooks, shared by every widget. The handle is
// any widget's native object — an NSView, an NSControl or an NSWindow — and
// the accessibility selectors are read and written generically (guarded by
// `respondsToSelector:`), so one pair of functions serves every widget rather
// than one pair per widget. Shared state, helpers and the main-queue
// marshalling come from osui_internal.h; the JNI entry points declared in
// osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// The accessibility selectors, declared generically
// ---------------------------------------------------------------------------

// `accessibilityLabel` / `accessibilityRole` (and their setters) are declared
// by AppKit's accessibility protocol on NSView / NSControl / NSWindow. Rather
// than import a protocol whose exact shape varies across SDKs, the selectors
// are declared here so they can be sent type-safely to any handle; every call
// is still guarded by `respondsToSelector:`, so a handle that does not carry
// the selector is a safe no-op (set) / neutral value (get). The protocol
// inherits `NSObject` so the guard's `respondsToSelector:` is in scope.
@protocol OsuiAccessibility <NSObject>
- (NSString *)accessibilityLabel;
- (void)setAccessibilityLabel:(NSString *)label;
- (NSString *)accessibilityRole;
- (void)setAccessibilityRole:(NSString *)role;
@end

// ---------------------------------------------------------------------------
// JNI entry points
// ---------------------------------------------------------------------------

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAccessibilitySetLabel(JNIEnv *env, jobject thiz,
    jlong handle, jstring label) {
  if (!handle) return;
  id<OsuiAccessibility> obj = (id<OsuiAccessibility>)(intptr_t)handle;
  NSString *nsLabel = osui_nsstring(env, label, "");
  osui_on_main(^{
    if ([obj respondsToSelector:@selector(setAccessibilityLabel:)]) {
      [obj setAccessibilityLabel:nsLabel];
    }
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nAccessibilityGetLabel(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  id<OsuiAccessibility> obj = (id<OsuiAccessibility>)(intptr_t)handle;
  __block NSString *label = @"";
  if (obj) {
    osui_on_main(^{
      if ([obj respondsToSelector:@selector(accessibilityLabel)]) {
        NSString *l = [obj accessibilityLabel];
        if (l) label = l;
      }
    });
  }
  if (!label) label = @"";
  return (*env)->NewStringUTF(env, [label UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAccessibilitySetRole(JNIEnv *env, jobject thiz,
    jlong handle, jstring role) {
  if (!handle) return;
  id<OsuiAccessibility> obj = (id<OsuiAccessibility>)(intptr_t)handle;
  NSString *nsRole = osui_nsstring(env, role, "AXUnknown");
  osui_on_main(^{
    if ([obj respondsToSelector:@selector(setAccessibilityRole:)]) {
      [obj setAccessibilityRole:nsRole];
    }
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nAccessibilityGetRole(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  id<OsuiAccessibility> obj = (id<OsuiAccessibility>)(intptr_t)handle;
  __block NSString *role = @"AXUnknown";
  if (obj) {
    osui_on_main(^{
      if ([obj respondsToSelector:@selector(accessibilityRole)]) {
        NSString *r = [obj accessibilityRole];
        if (r) role = r;
      }
    });
  }
  if (!role) role = @"AXUnknown";
  return (*env)->NewStringUTF(env, [role UTF8String]);
}