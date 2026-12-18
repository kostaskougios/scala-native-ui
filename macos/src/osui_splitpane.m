// Split pane — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// The divider-position accessor
//
// The SDK header no longer declares positionOfDividerAtIndex: — the
// arranged-subviews API replaced it — but the selector still resolves at
// runtime (probe-verified on the current OS). It is declared here so the read
// can use it when present; respondsToSelector: guards the call and a
// frame-derived fallback covers a future OS that drops it.
// ---------------------------------------------------------------------------
@interface NSSplitView (OsuiDividerPosition)
- (CGFloat)positionOfDividerAtIndex:(NSInteger)dividerIndex;
@end

// ---------------------------------------------------------------------------
// Split pane target
//
// The NSSplitView is an NSView, not an NSControl, so it has no native disabled
// state of its own. The user's enabled intent is therefore remembered on this
// target and round-tripped (the same trick the panel and stack use for their
// switches), with no native switch to apply it to.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the split
// pane it serves; the disposal module releases it when the split pane goes.
// ---------------------------------------------------------------------------

@interface OsuiSplitTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The user's enabled intent; the split view has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;
@end

@implementation OsuiSplitTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _userEnabled = YES;
  }
  return self;
}

@end

// The target for the split pane with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiSplitTarget *osui_split_target(jlong handle) {
  if (!g_splitTargets) return NULL;
  OsuiSplitTarget *t = g_splitTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiSplitTarget class]] ? t : NULL;
}

// The osui.common.SplitOrientation jniValues: Horizontal (panes side by side)
// is a vertical split view in AppKit terms — the dividers run up and down —
// and Vertical (panes stacked) the opposite.
#define OSUI_SPLIT_HORIZONTAL 0
#define OSUI_SPLIT_VERTICAL   1

@interface OsuiSplitView : NSSplitView
@end

@implementation OsuiSplitView

// Keep the divider anchored to its last leading-edge position as the split
// view resizes. The trailing pane absorbs the size change, as expected for a
// dock beside an editor; after the user drags the divider, that new position
// becomes the one the next resize preserves.
- (void)resizeSubviewsWithOldSize:(NSSize)oldSize {
  BOOL vertical = [self isVertical];
  NSArray<NSView *> *panes = [self subviews];
  CGFloat leadingExtent = 0;
  if (panes.count > 1) {
    NSRect leadingFrame = panes[0].frame;
    leadingExtent = vertical ? NSWidth(leadingFrame) : NSHeight(leadingFrame);
  }

  [super resizeSubviewsWithOldSize:oldSize];

  if (panes.count > 1) {
    [self setPosition:leadingExtent ofDividerAtIndex:0];
  }
}

@end

// The position of the split view's first divider, or 0 when it holds fewer
// than two panes — there is no divider. The position is measured from the
// leading edge in the split view's own coordinate system, which is flipped
// (probe-verified): the left edge when the panes sit side by side, the top
// edge when they are stacked.
static CGFloat osui_split_position(NSSplitView *split) {
  if ([[split subviews] count] < 2) return 0;
  if ([split respondsToSelector:@selector(positionOfDividerAtIndex:)])
    return [split positionOfDividerAtIndex:0];
  // Fallback for an OS that drops the selector: the leading pane's leading
  // extent. The split view is flipped (probe-verified), so the stacked pane's
  // height is its distance from the top edge.
  NSRect first = [[[split subviews] firstObject] frame];
  return [split isVertical] ? first.size.width : first.size.height;
}

// Parent `pane` into the split view, however it was created, and re-tile: the
// panes, plus the dividers between them, fill the split view again. Adding or
// removing a subview leaves the layout unadjusted until adjustSubviews
// re-tiles it (probe-verified), so both paths call it. Must be called on the
// main thread.
static void osui_split_add_pane(NSSplitView *split, NSView *view) {
  if (!split || !view) return;
  if ([[split subviews] indexOfObject:view] != NSNotFound) {
    // Already a pane: re-tile in place so the divider space is made explicit.
    [split adjustSubviews];
    return;
  }
  // Detach the view from any previous parent so the split view can adopt it.
  [view removeFromSuperview];
  [split addSubview:view];
  [split adjustSubviews];
}

// Detach `pane` from the split view and re-tile the remaining panes. A no-op
// if the view is not a pane of the split view. Removing the subview removes
// the arranged pane with it (the split view arranges all its subviews by
// default, probe-verified). Must be called on the main thread.
static void osui_split_remove_pane(NSSplitView *split, NSView *view) {
  if (!split || !view) return;
  if ([[split subviews] indexOfObject:view] == NSNotFound) return;
  [view removeFromSuperview];
  [split adjustSubviews];
}

// ---------------------------------------------------------------------------
// Split pane (NSSplitView)
//
// A split pane is a container that divides its area into panes separated by a
// divider the user can drag. It is an NSSplitView placed inside a window (or
// another container) that adopts child widgets as panes. It fires no events of
// its own — tiling the panes and dragging a divider are layout actions. The
// handle is the NSSplitView.
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSplitPaneCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h, jint orientation) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSSplitView *split = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      split = [[OsuiSplitView alloc] initWithFrame:frame];
      // Horizontal (panes side by side) is a vertical split view in AppKit
      // terms — the dividers run up and down; Vertical (panes stacked) is the
      // opposite. The orientation is fixed at creation.
      [split setVertical:(orientation == OSUI_SPLIT_VERTICAL ? NO : YES)];

      OsuiSplitTarget *target =
          [[OsuiSplitTarget alloc] initWithHandle:(jlong)(intptr_t)split];
      if (!g_splitTargets) g_splitTargets = [[NSMutableDictionary alloc] init];
      g_splitTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)split]] = target;

      osui_attach_view(parentView, split);
    }
  });
  return (jlong)(intptr_t)split;
}

// Parent `pane` into the split view and re-tile the panes. Idempotent: a view
// that is already a pane is re-tiled in place.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneAddPane(JNIEnv *env, jobject thiz,
    jlong handle, jlong pane) {
  (void)env;
  (void)thiz;
  NSSplitView *split = (NSSplitView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)pane;
  if (!split || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      osui_split_add_pane(split, view);
    }
  });
}

// Detach `pane` from the split view and re-tile the remaining panes.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneRemovePane(JNIEnv *env, jobject thiz,
    jlong handle, jlong pane) {
  (void)env;
  (void)thiz;
  NSSplitView *split = (NSSplitView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)pane;
  if (!split || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      osui_split_remove_pane(split, view);
    }
  });
}

// The position of the first divider, from the leading edge; 0 when the split
// view holds fewer than two panes.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nSplitPaneGetDividerPosition(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block jint pos = 0;
  NSSplitView *split = (NSSplitView *)(intptr_t)handle;
  if (split) {
    osui_on_main(^{ pos = (jint)osui_split_position(split); });
  }
  return pos;
}

// A position the panes cannot honour is clamped, as dragging the divider there
// would be (probe-verified); writing when the split view holds fewer than two
// panes is ignored — there is no divider.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneSetDividerPosition(JNIEnv *env,
    jobject thiz, jlong handle, jint position) {
  (void)env;
  (void)thiz;
  NSSplitView *split = (NSSplitView *)(intptr_t)handle;
  if (!split) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([[split subviews] count] < 2) return;   // no divider: ignore
      [split setPosition:(CGFloat)position ofDividerAtIndex:0];
    }
  });
}

// The split view has no native enabled state (it is an NSView, not an
// NSControl), so `enabled` is the user intent remembered on the target.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiSplitTarget *target = osui_split_target(handle);
    if (target) target.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSplitPaneIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiSplitTarget *target = osui_split_target(handle);
    e = target ? target.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSSplitView *split = (NSSplitView *)(intptr_t)handle;
  if (!split) return;
  osui_on_main(^{
    [split setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSplitPaneIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSSplitView *split = (NSSplitView *)(intptr_t)handle;
  if (!split) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [split isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSSplitView *split = (NSSplitView *)(intptr_t)handle;
  if (!split) return;
  osui_on_main(^{
    [split setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSSplitView *split = (NSSplitView *)(intptr_t)handle;
  if (split) {
    osui_on_main(^{ frame = [split frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}