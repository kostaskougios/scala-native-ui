// Screens — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.
//
// A screen is an environment fact, not a widget: AppKit owns the NSScreen
// objects (this module never releases them), and there is no handle to hold
// — every read is an index into [NSScreen screens], taken on the main queue
// and guarded (an out-of-range index reads as an empty name, a zero frame,
// a scale of 1.0 and not-main). The Scala side snapshots the values it
// reads (osui.ui.Screens), so a screen is identified only for the duration
// of the call that reads it.
//
// The window query resolves a window's screen to its index in the same
// enumeration, so "which screen is this window on" and "enumerate the
// screens" share one ordering. Placement is the caller's: AppKit has no
// setScreen: on NSWindow (probe-verified — an unrecognized selector), so a
// window is moved onto a screen by setting its frame within that screen's
// frame, and [window screen] tracks the frame (probe-verified).

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Screens JNI functions
// ---------------------------------------------------------------------------

// The number of connected screens.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nScreensCount(JNIEnv *env, jobject thiz) {
  (void)env;
  (void)thiz;
  __block jint count = 0;
  osui_on_main(^{
    count = (jint)[[NSScreen screens] count];
  });
  return count;
}

// The name of the screen at `index` — its localised name where the toolkit
// has one — or the empty string when the index is out of range.
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nScreensGetName(JNIEnv *env, jobject thiz,
    jint index) {
  (void)thiz;
  __block NSString *name = @"";
  osui_on_main(^{
    NSArray<NSScreen *> *screens = [NSScreen screens];
    if (index >= 0 && index < (jint)[screens count]) {
      NSString *n = [(NSScreen *)screens[(NSUInteger)index] localizedName];
      if (n) name = n;
    }
  });
  return (*env)->NewStringUTF(env, [name UTF8String]);
}

// Writes {x, y, width, height} of the screen at `index` into the supplied
// 4-element int array; an out-of-range index writes zeros. The frame is in
// screen coordinates (AppKit's origin is the bottom-left of the main screen,
// and a screen placed to its left or below has a negative origin).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScreensGetBounds(JNIEnv *env, jobject thiz,
    jint index, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  osui_on_main(^{
    NSArray<NSScreen *> *screens = [NSScreen screens];
    if (index >= 0 && index < (jint)[screens count]) {
      frame = [(NSScreen *)screens[(NSUInteger)index] frame];
    }
  });

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// The screen's backing scale factor — pixels per point, the toolkit's DPI
// awareness — or 1.0 when the index is out of range.
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nScreensGetScaleFactor(JNIEnv *env,
    jobject thiz, jint index) {
  (void)env;
  (void)thiz;
  __block double scale = 1.0;
  osui_on_main(^{
    NSArray<NSScreen *> *screens = [NSScreen screens];
    if (index >= 0 && index < (jint)[screens count]) {
      scale = [(NSScreen *)screens[(NSUInteger)index] backingScaleFactor];
    }
  });
  return scale;
}

// Whether the screen at `index` hosts the menu bar — the "main" screen.
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nScreensIsMain(JNIEnv *env, jobject thiz,
    jint index) {
  (void)env;
  (void)thiz;
  __block BOOL isMain = NO;
  osui_on_main(^{
    NSArray<NSScreen *> *screens = [NSScreen screens];
    if (index >= 0 && index < (jint)[screens count]) {
      isMain = ([(NSScreen *)screens[(NSUInteger)index] isEqual:[NSScreen mainScreen]]);
    }
  });
  return (jboolean)isMain;
}

// The index of the screen `window` is on in [NSScreen screens], or -1 when
// the window has no screen (no handle, no display, or a disposed window).
// The index shares its ordering with the enumeration above, so the Scala
// side can read the screen's properties by it.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nWindowScreenIndex(JNIEnv *env, jobject thiz,
    jlong window) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)window;
  if (!win) return -1;
  __block jint index = -1;
  osui_on_main(^{
    NSScreen *screen = [win screen];
    if (screen) {
      NSUInteger found = [[NSScreen screens] indexOfObject:screen];
      if (found != NSNotFound) index = (jint)found;
    }
  });
  return index;
}