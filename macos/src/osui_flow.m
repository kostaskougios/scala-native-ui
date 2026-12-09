// Flow layout — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Flow layout view
//
// A flow lays its children out in rows, wrapping a child that no longer fits
// the container's width onto a new row beneath it. AppKit has no built-in flow
// layout view, so the bridge provides one as a custom NSView subclass that
// positions its subviews itself. Every child keeps its own size — the flow only
// positions the children, it never resizes them. The flow is an NSView, not an
// NSControl, so it has no native disabled state: the user's enabled intent is
// remembered on the view and round-tripped (the trick the panel and stack use
// for their switches).
//
// Layout runs wherever the geometry can change, so it is deterministic with
// and without an event loop: the `addSubview:` override (a child created with
// this view as its parent is laid out immediately) and the mutating JNI calls
// below (add / remove / bounds / spacing), which a test JVM without an event
// loop relies on. The layout is idempotent, so the passes can overlap harmlessly.
//
// Coordinates: AppKit's origin is the bottom-left and y grows upwards, so rows
// are placed from the top edge downwards. A row's children are top-aligned
// within it, and a row is as tall as its tallest child.
// ---------------------------------------------------------------------------

@interface OsuiFlowView : NSView

/// The gap (in points) between two flowed children, on both axes.
@property(nonatomic) NSInteger spacing;
/// The user's enabled intent; the view has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;

@end

// Position the flow's children in rows, wrapping at the container's width. Must
// be called on the main thread.
static void osui_flow_apply(OsuiFlowView *flow) {
  if (!flow) return;
  NSArray<NSView *> *kids = [flow subviews];
  CGFloat width = NSWidth([flow bounds]);
  CGFloat x = 0;                        // cursor along the current row
  CGFloat y = NSHeight([flow bounds]);  // top edge of the current row
  CGFloat rowMaxH = 0;                  // tallest child in the current row
  for (NSView *kid in kids) {
    NSRect f = [kid frame];
    CGFloat cw = f.size.width;
    CGFloat ch = f.size.height;
    if (x > 0 && (x + cw) > width) {
      // The child no longer fits: start a new row beneath this one.
      x = 0;
      y = y - (rowMaxH + (CGFloat)flow.spacing);
      rowMaxH = 0;
    }
    [kid setFrame:NSMakeRect(x, y - ch, cw, ch)];
    x = x + cw + (CGFloat)flow.spacing;
    if (ch > rowMaxH) rowMaxH = ch;
  }
}

@implementation OsuiFlowView

// A child added to the flow is laid out immediately, whether it arrived through
// osui_attach_view (created with this view as its parent) or through re-parenting.
- (void)addSubview:(NSView *)view {
  [super addSubview:view];
  osui_flow_apply(self);
}

@end

// ---------------------------------------------------------------------------
// Flow (flow layout container)
//
// A flow is a container that lays its children out in rows, wrapping at the
// container's width. The handle is the OsuiFlowView. It fires no events of its
// own — laying children out is a layout action, not a user gesture the flow
// reports.
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFlowCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiFlowView *flow = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      flow = [[OsuiFlowView alloc] initWithFrame:frame];
      flow.spacing = 0;
      flow.userEnabled = YES;
      osui_attach_view(parentView, flow);
    }
  });
  return (jlong)(intptr_t)flow;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetSpacing(JNIEnv *env, jobject thiz,
    jlong handle, jint spacing) {
  (void)env;
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (!flow) return;
  osui_on_main(^{
    flow.spacing = (NSInteger)spacing;
    osui_flow_apply(flow);   // a new gap changes the wrap point: re-lay out
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nFlowGetSpacing(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  __block jint s = 0;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (flow) {
    osui_on_main(^{ s = (jint)flow.spacing; });
  }
  return s;
}

// The view has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the view.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (!flow) return;
  osui_on_main(^{
    flow.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFlowIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  osui_on_main(^{
    e = flow ? flow.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (!flow) return;
  osui_on_main(^{
    [flow setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFlowIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (!flow) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [flow isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (!flow) return;
  osui_on_main(^{
    [flow setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
    osui_flow_apply(flow);   // a resize changes the wrap point: re-lay out
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (flow) {
    osui_on_main(^{ frame = [flow frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// Parent `child` into the flow; the `addSubview:` override re-lays it out. A
// no-op if the view is already a child of the flow.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!flow || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([flow.subviews indexOfObject:view] != NSNotFound) return;   // already a child
      // Detach the view from any previous parent so the flow can adopt it.
      [view removeFromSuperview];
      [flow addSubview:view];
    }
  });
}

// Detach `child` from the flow and re-lay out the remaining children.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!flow || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([flow.subviews indexOfObject:view] == NSNotFound) return;   // not a child
      [view removeFromSuperview];
      osui_flow_apply(flow);   // removeFromSuperview fires no hook: re-lay out
    }
  });
}

