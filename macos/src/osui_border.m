// Border layout — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Border layout view
//
// A border places its children into five named regions around the edges of the
// container: north (the top edge), south (the bottom edge), east (the right
// edge), west (the left edge) and centre (the middle). Each region holds at
// most one child. As with the flow and grid, AppKit has no built-in border
// layout view, so the bridge provides one as a custom NSView subclass. The
// border is an NSView, not an NSControl, so its enabled intent is remembered on
// the view (the flow's trick).
//
// Unlike the flow and grid — which only position their children — a border
// *sizes* its children to the region they occupy: north and south span the full
// width at the child's own height, east and west take the child's own width at
// the full height of the band left between north and south, and centre fills
// whatever is left over. Because the layout resizes its children, a re-layout
// must not read back a frame a previous layout already resized: each child's
// own size (its bounds when the border first saw it) is remembered on the child
// (an associated object, like the stack's fill constraints) and the regions are
// built around the remembered size.
//
// Layout runs wherever the geometry can change (the `addSubview:` override and
// the mutating JNI calls below), and is idempotent, so it is deterministic with
// and without an event loop. Coordinates are as for the flow: the origin is the
// bottom-left and y grows upwards, so north is the top edge and south the bottom.
// ---------------------------------------------------------------------------

typedef NS_ENUM(NSInteger, OsuiBorderRegion) {
  OsuiBorderRegionNorth = 0,
  OsuiBorderRegionSouth = 1,
  OsuiBorderRegionEast = 2,
  OsuiBorderRegionWest = 3,
  OsuiBorderRegionCenter = 4,
};

@interface OsuiBorderView : NSView

/// The gap (in points) between two adjacent regions, on both axes.
@property(nonatomic) NSInteger spacing;
/// The user's enabled intent; the view has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;

@end

// The region each child is placed into, stored on the child itself.
static const void *kOsuiBorderRegionKey = &kOsuiBorderRegionKey;
// The size each child's region is built around, stored on the child itself.
static const void *kOsuiBorderPrefSizeKey = &kOsuiBorderPrefSizeKey;

// The region `view` is placed into (Centre when it has never been given one).
static OsuiBorderRegion osui_border_region(NSView *view) {
  NSNumber *n = objc_getAssociatedObject(view, kOsuiBorderRegionKey);
  return n ? (OsuiBorderRegion)n.integerValue : OsuiBorderRegionCenter;
}

// The size `view`'s region is built around: its bounds the first time the
// border sees it, remembered so a later re-layout does not read back a frame a
// previous layout already resized. Must be called on the main thread.
static NSSize osui_border_pref_size(NSView *view) {
  NSValue *v = objc_getAssociatedObject(view, kOsuiBorderPrefSizeKey);
  if (v) return v.sizeValue;
  NSSize size = [view frame].size;
  objc_setAssociatedObject(view, kOsuiBorderPrefSizeKey,
                           [NSValue valueWithSize:size],
                           OBJC_ASSOCIATION_RETAIN_NONATOMIC);
  return size;
}

// Position the border's children in their regions. Must be called on the main
// thread.
static void osui_border_apply(OsuiBorderView *border) {
  if (!border) return;
  NSArray<NSView *> *kids = [border subviews];
  if ([kids count] == 0) return;
  CGFloat width = NSWidth([border bounds]);
  CGFloat height = NSHeight([border bounds]);
  CGFloat spacing = (CGFloat)border.spacing;

  // Remember every child's own size before any frame is written in this pass.
  // A child created with the border as its parent is laid out — and resized —
  // by the `addSubview:` hook before it is ever assigned its real region, so
  // this is the only pass that can see the child's creation bounds. Recording
  // up front (rather than only for the edge children) means a later re-layout
  // never reads back a frame a previous layout already resized.
  for (NSView *kid in kids) osui_border_pref_size(kid);

  // Find the child in each region — at most one per region.
  NSView *north = nil, *south = nil, *east = nil, *west = nil, *centre = nil;
  for (NSView *kid in kids) {
    switch (osui_border_region(kid)) {
      case OsuiBorderRegionNorth: north = kid; break;
      case OsuiBorderRegionSouth: south = kid; break;
      case OsuiBorderRegionEast: east = kid; break;
      case OsuiBorderRegionWest: west = kid; break;
      default: centre = kid; break;
    }
  }

  // The sizes the edge regions are built around (the children's remembered
  // bounds, recorded above, so a re-layout does not read back a resized frame).
  CGFloat nH = north ? osui_border_pref_size(north).height : 0;
  CGFloat sH = south ? osui_border_pref_size(south).height : 0;
  CGFloat eW = east ? osui_border_pref_size(east).width : 0;
  CGFloat wW = west ? osui_border_pref_size(west).width : 0;

  // The middle band: the space between north and south.
  CGFloat bandTop = height - (north ? nH + spacing : 0);
  CGFloat bandBottom = south ? sH + spacing : 0;
  if (bandBottom > bandTop) bandBottom = bandTop;
  CGFloat bandH = bandTop - bandBottom;

  // The centre column: the space between west and east.
  CGFloat centreX0 = west ? wW + spacing : 0;
  CGFloat centreX1 = width - (east ? eW + spacing : 0);
  if (centreX1 < centreX0) centreX1 = centreX0;
  CGFloat centreW = centreX1 - centreX0;

  if (north) [north setFrame:NSMakeRect(0, height - nH, width, nH)];
  if (south) [south setFrame:NSMakeRect(0, 0, width, sH)];
  if (west) [west setFrame:NSMakeRect(0, bandBottom, wW, bandH)];
  if (east) [east setFrame:NSMakeRect(width - eW, bandBottom, eW, bandH)];
  if (centre) [centre setFrame:NSMakeRect(centreX0, bandBottom, centreW, bandH)];
}

@implementation OsuiBorderView

// A child added to the border is laid out immediately, whether it arrived
// through osui_attach_view (created with this view as its parent) or through
// re-parenting.
- (void)addSubview:(NSView *)view {
  [super addSubview:view];
  osui_border_apply(self);
}

@end

// ---------------------------------------------------------------------------
// Border (border layout container)
//
// A border is a container that places its children into five named regions
// around the edges of the container. The handle is the OsuiBorderView. It fires
// no events of its own — laying children out is a layout action, not a user
// gesture the border reports.
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nBorderCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiBorderView *border = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      border = [[OsuiBorderView alloc] initWithFrame:frame];
      border.spacing = 0;
      border.userEnabled = YES;
      osui_attach_view(parentView, border);
    }
  });
  return (jlong)(intptr_t)border;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderSetSpacing(JNIEnv *env, jobject thiz,
    jlong handle, jint spacing) {
  (void)env;
  (void)thiz;
  OsuiBorderView *border = (OsuiBorderView *)(intptr_t)handle;
  if (!border) return;
  osui_on_main(^{
    border.spacing = (NSInteger)spacing;
    osui_border_apply(border);   // a new gap changes the region sizes
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nBorderGetSpacing(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  __block jint s = 0;
  OsuiBorderView *border = (OsuiBorderView *)(intptr_t)handle;
  if (border) {
    osui_on_main(^{ s = (jint)border.spacing; });
  }
  return s;
}

// The view has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the view.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  (void)thiz;
  OsuiBorderView *border = (OsuiBorderView *)(intptr_t)handle;
  if (!border) return;
  osui_on_main(^{
    border.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nBorderIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  OsuiBorderView *border = (OsuiBorderView *)(intptr_t)handle;
  osui_on_main(^{
    e = border ? border.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  OsuiBorderView *border = (OsuiBorderView *)(intptr_t)handle;
  if (!border) return;
  osui_on_main(^{
    [border setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nBorderIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  OsuiBorderView *border = (OsuiBorderView *)(intptr_t)handle;
  if (!border) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [border isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  OsuiBorderView *border = (OsuiBorderView *)(intptr_t)handle;
  if (!border) return;
  osui_on_main(^{
    [border setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
    osui_border_apply(border);   // a resize changes the region sizes
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  OsuiBorderView *border = (OsuiBorderView *)(intptr_t)handle;
  if (border) {
    osui_on_main(^{ frame = [border frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// Parent `child` into `region` and re-lay it out. The region is remembered on
// the child so the layout can place it; a child that arrives through
// osui_attach_view (created with this view as its parent) is laid out by the
// `addSubview:` override.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child, jint region) {
  (void)env;
  (void)thiz;
  OsuiBorderView *border = (OsuiBorderView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!border || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      // Remember the region on the child so the layout can place it.
      objc_setAssociatedObject(view, kOsuiBorderRegionKey, @(region),
                               OBJC_ASSOCIATION_RETAIN_NONATOMIC);
      if ([border.subviews indexOfObject:view] != NSNotFound) {
        // Already a child: just re-lay out for the (possibly new) region.
        osui_border_apply(border);
      } else {
        // Detach the view from any previous parent so the border can adopt it.
        [view removeFromSuperview];
        // The `addSubview:` override re-lays it out.
        [border addSubview:view];
      }
    }
  });
}

// Detach `child` from the border and re-lay out the remaining children.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiBorderView *border = (OsuiBorderView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!border || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([border.subviews indexOfObject:view] == NSNotFound) return;   // not a child
      [view removeFromSuperview];
      osui_border_apply(border);   // removeFromSuperview fires no hook: re-lay out
    }
  });
}
