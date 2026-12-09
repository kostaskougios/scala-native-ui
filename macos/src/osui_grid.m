// Grid layout — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Grid layout view
//
// A grid arranges its children in a fixed number of columns, row by row; the
// cells are uniform (as large as the largest child) and every child keeps its
// own size, placed at the top-left of its cell. As with the flow, AppKit has no
// built-in grid layout view, so the bridge provides one as a custom NSView
// subclass. The grid is an NSView, not an NSControl, so its enabled intent is
// remembered on the view (the flow's trick).
//
// Layout runs wherever the geometry can change (the `addSubview:` override and
// the mutating JNI calls below), and is idempotent, so it is deterministic with
// and without an event loop. Coordinates are as for the flow: rows are placed
// from the top edge downwards.
// ---------------------------------------------------------------------------

@interface OsuiGridView : NSView

/// The number of columns children are arranged into; clamped to at least 1.
@property(nonatomic) NSInteger columns;
/// The gap (in points) between two grid cells, on both axes.
@property(nonatomic) NSInteger spacing;
/// The user's enabled intent; the view has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;

@end

// Position the grid's children in uniform cells, `columns` per row. Must be
// called on the main thread.
static void osui_grid_apply(OsuiGridView *grid) {
  if (!grid) return;
  NSArray<NSView *> *kids = [grid subviews];
  if ([kids count] == 0) return;
  NSInteger columns = grid.columns;
  if (columns < 1) columns = 1;
  CGFloat height = NSHeight([grid bounds]);
  CGFloat spacing = (CGFloat)grid.spacing;
  // A uniform cell: as large as the largest child, so the biggest child fits.
  CGFloat cellW = 0, cellH = 0;
  for (NSView *kid in kids) {
    NSRect f = [kid frame];
    if (f.size.width > cellW) cellW = f.size.width;
    if (f.size.height > cellH) cellH = f.size.height;
  }
  for (NSInteger i = 0; i < (NSInteger)[kids count]; i++) {
    NSView *kid = kids[i];
    NSRect f = [kid frame];
    NSInteger col = i % columns;
    NSInteger row = i / columns;
    CGFloat x = (CGFloat)col * (cellW + spacing);
    CGFloat yTop = height - (CGFloat)row * (cellH + spacing);
    // The child keeps its own size, placed at the top-left of its cell.
    [kid setFrame:NSMakeRect(x, yTop - f.size.height, f.size.width, f.size.height)];
  }
}

@implementation OsuiGridView

// A child added to the grid is laid out immediately, whether it arrived through
// osui_attach_view (created with this view as its parent) or through re-parenting.
- (void)addSubview:(NSView *)view {
  [super addSubview:view];
  osui_grid_apply(self);
}

@end

// ---------------------------------------------------------------------------
// Grid (grid layout container)
//
// A grid is a container that arranges its children in a fixed number of
// columns. The handle is the OsuiGridView. It fires no events of its own —
// laying children out is a layout action, not a user gesture the grid reports.
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nGridCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiGridView *grid = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      grid = [[OsuiGridView alloc] initWithFrame:frame];
      grid.columns = 1;
      grid.spacing = 0;
      grid.userEnabled = YES;
      osui_attach_view(parentView, grid);
    }
  });
  return (jlong)(intptr_t)grid;
}

// A value below 1 is clamped to 1 — a grid with no columns has nowhere to put
// a child.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridSetColumns(JNIEnv *env, jobject thiz,
    jlong handle, jint columns) {
  (void)env;
  (void)thiz;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  if (!grid) return;
  osui_on_main(^{
    grid.columns = (columns < 1) ? 1 : (NSInteger)columns;
    osui_grid_apply(grid);   // a new column count changes the placement
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nGridGetColumns(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  __block jint c = 1;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  if (grid) {
    osui_on_main(^{ c = (jint)grid.columns; });
  }
  return c;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridSetSpacing(JNIEnv *env, jobject thiz,
    jlong handle, jint spacing) {
  (void)env;
  (void)thiz;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  if (!grid) return;
  osui_on_main(^{
    grid.spacing = (NSInteger)spacing;
    osui_grid_apply(grid);   // a new gap changes the placement
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nGridGetSpacing(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  __block jint s = 0;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  if (grid) {
    osui_on_main(^{ s = (jint)grid.spacing; });
  }
  return s;
}

// The view has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the view.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  (void)thiz;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  if (!grid) return;
  osui_on_main(^{
    grid.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nGridIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  osui_on_main(^{
    e = grid ? grid.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  if (!grid) return;
  osui_on_main(^{
    [grid setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nGridIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  if (!grid) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [grid isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  if (!grid) return;
  osui_on_main(^{
    [grid setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
    osui_grid_apply(grid);   // a resize changes the placement
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  if (grid) {
    osui_on_main(^{ frame = [grid frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// Parent `child` into the grid; the `addSubview:` override re-lays it out. A
// no-op if the view is already a child of the grid.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!grid || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([grid.subviews indexOfObject:view] != NSNotFound) return;   // already a child
      // Detach the view from any previous parent so the grid can adopt it.
      [view removeFromSuperview];
      [grid addSubview:view];
    }
  });
}

// Detach `child` from the grid and re-lay out the remaining children.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiGridView *grid = (OsuiGridView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!grid || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([grid.subviews indexOfObject:view] == NSNotFound) return;   // not a child
      [view removeFromSuperview];
      osui_grid_apply(grid);   // removeFromSuperview fires no hook: re-lay out
    }
  });
}

