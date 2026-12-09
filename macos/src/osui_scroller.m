// Scrollable content container — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Scrollable content container view
//
// A scroller is an NSScrollView whose document view is the content: the scroll
// view shows as much of the content as fits and provides scrollers for the
// rest. AppKit's scroll view already does all of this, so the bridge does not
// subclass it for behaviour — only to remember the user's enabled intent, the
// same trick the flow and border use (the scroll view is an NSView, not an
// NSControl, so it has no native disabled state of its own).
//
// A scroller holds at most one piece of content: adopting a second replaces the
// one already there. The content keeps its own size, which is the size of the
// scrollable area. The scroller fires no events of its own — scrolling is a
// view action, not a user gesture the scroller reports.
// ---------------------------------------------------------------------------

@interface OsuiScrollerView : NSScrollView

/// The user's enabled intent; the view has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;

@end

@implementation OsuiScrollerView

@end

// ---------------------------------------------------------------------------
// Scrollable content container (scroller)
//
// A scroller is a container whose content scrolls when it outgrows the visible
// area. The handle is the OsuiScrollerView. It fires no events of its own.
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nScrollerCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiScrollerView *scroll = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      scroll = [[OsuiScrollerView alloc] initWithFrame:frame];
      scroll.userEnabled = YES;
      [scroll setHasVerticalScroller:YES];
      [scroll setHasHorizontalScroller:YES];
      [scroll setBorderType:NSBezelBorder];
      osui_attach_view(parentView, scroll);
    }
  });
  return (jlong)(intptr_t)scroll;
}

// The view has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the view.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  (void)thiz;
  OsuiScrollerView *scroll = (OsuiScrollerView *)(intptr_t)handle;
  if (!scroll) return;
  osui_on_main(^{
    scroll.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nScrollerIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  OsuiScrollerView *scroll = (OsuiScrollerView *)(intptr_t)handle;
  osui_on_main(^{
    e = scroll ? scroll.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  OsuiScrollerView *scroll = (OsuiScrollerView *)(intptr_t)handle;
  if (!scroll) return;
  osui_on_main(^{
    [scroll setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nScrollerIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  OsuiScrollerView *scroll = (OsuiScrollerView *)(intptr_t)handle;
  if (!scroll) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [scroll isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  OsuiScrollerView *scroll = (OsuiScrollerView *)(intptr_t)handle;
  if (!scroll) return;
  osui_on_main(^{
    [scroll setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  OsuiScrollerView *scroll = (OsuiScrollerView *)(intptr_t)handle;
  if (scroll) {
    osui_on_main(^{ frame = [scroll frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// Adopt `child` as the scroller's content: detach it from any previous parent
// and make it the scroll view's document view. A scroller holds at most one
// piece of content, so the one already there (if any) is replaced. The content
// keeps its own frame, which is the size of the scrollable area.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiScrollerView *scroll = (OsuiScrollerView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!scroll || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      // Detach the view from any previous parent so the scroller can adopt it
      // as its content.
      [view removeFromSuperview];
      [scroll setDocumentView:view];
    }
  });
}

// Detach the scroller's content, if it is `child`. The content view is left
// alive (this module never releases views); the scroller simply shows none.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiScrollerView *scroll = (OsuiScrollerView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!scroll || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([scroll documentView] != view) return;   // not the content
      [view removeFromSuperview];
      [scroll setDocumentView:nil];
    }
  });
}