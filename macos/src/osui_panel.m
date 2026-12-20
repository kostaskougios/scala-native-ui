// Panel and group box — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Panel / group box target
//
// The NSBox is an NSView, not an NSControl, so it has no native disabled state
// of its own. The user's enabled intent is therefore remembered on this target
// and round-tripped (the same trick the progress bar uses for its switch), with
// no native switch to apply it to.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the box it
// serves.
// ---------------------------------------------------------------------------

@interface OsuiBoxTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The user's enabled intent; the box has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;
@end

@implementation OsuiBoxTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _userEnabled = YES;
  }
  return self;
}

@end

@interface OsuiPanelContentView : NSView
@end

@implementation OsuiPanelContentView

// Panel children use the toolkit's bottom-left-origin rectangle coordinates.
- (BOOL)isFlipped {
  return NO;
}

@end

@interface OsuiPanelBox : NSBox
@end

@implementation OsuiPanelBox

- (void)resizeSubviewsWithOldSize:(NSSize)oldSize {
  [super resizeSubviewsWithOldSize:oldSize];
  [self.contentView setFrame:self.bounds];
}

@end

// The target for the panel / group box with the given handle, or NULL. Must be
// called on the main thread (the dictionary is main-thread only), which is
// always the case inside an osui_on_main block.
static OsuiBoxTarget *osui_box_target(jlong handle) {
  if (!g_boxTargets) return NULL;
  OsuiBoxTarget *t = g_boxTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiBoxTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Panel (NSBox container)
//
// A panel is the generic container: a plain NSBox placed inside a window (or
// another container) that adopts child widgets as subviews. It fires no events
// of its own — it is the surface other widgets are laid out on. The handle is
// the NSBox.
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nPanelCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSBox *box = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      box = [[OsuiPanelBox alloc] initWithFrame:frame];
      // A plain panel: a box without a titled border. The title is cleared
      // like the group box's — a box that keeps the toolkit's default title
      // would draw that stray label over its top edge.
      [box setBoxType:NSBoxSecondary];
      [box setTitle:@""];
      [box setTitlePosition:NSNoTitle];
      [box setContentViewMargins:NSZeroSize];
      OsuiPanelContentView *content =
          [[OsuiPanelContentView alloc] initWithFrame:[box bounds]];
      [box setContentView:content];
      [content setFrame:[box bounds]];
      [content setAutoresizingMask:NSViewWidthSizable | NSViewHeightSizable];
      [content release];

      OsuiBoxTarget *target =
          [[OsuiBoxTarget alloc] initWithHandle:(jlong)(intptr_t)box];
      if (!g_boxTargets) g_boxTargets = [[NSMutableDictionary alloc] init];
      g_boxTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)box]] = target;

      osui_attach_view(parentView, box);
    }
  });
  return (jlong)(intptr_t)box;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPanelSetBackground(JNIEnv *env,
    jobject thiz, jlong handle, jdouble red, jdouble green, jdouble blue, jdouble alpha) {
  (void)env;
  (void)thiz;
  NSBox *box = (NSBox *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setBoxType:NSBoxCustom];
    [box setFillColor:[NSColor colorWithSRGBRed:red green:green blue:blue alpha:alpha]];
    [box setNeedsDisplay:YES];
  });
}

// The box has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the target.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPanelSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiBoxTarget *target = osui_box_target(handle);
    if (target) target.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nPanelIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiBoxTarget *target = osui_box_target(handle);
    e = target ? target.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPanelSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSBox *box = (NSBox *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nPanelIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSBox *box = (NSBox *)(intptr_t)handle;
  if (!box) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [box isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPanelSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSBox *box = (NSBox *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPanelGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSBox *box = (NSBox *)(intptr_t)handle;
  if (box) {
    osui_on_main(^{ frame = [box frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Group box (titled NSBox container)
//
// A group box is a panel in all but appearance: the same NSBox, but its border
// carries a title labelling the group. Only creation and the title differ from
// the panel; the enabled/visibility/bounds operations are the same.
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nGroupBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSBox *box = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      box = [[NSBox alloc] initWithFrame:frame];
      // A group box: a box with a titled border, starting untitled.
      [box setBoxType:NSBoxPrimary];
      [box setTitle:@""];

      OsuiBoxTarget *target =
          [[OsuiBoxTarget alloc] initWithHandle:(jlong)(intptr_t)box];
      if (!g_boxTargets) g_boxTargets = [[NSMutableDictionary alloc] init];
      g_boxTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)box]] = target;

      osui_attach_view(parentView, box);
    }
  });
  return (jlong)(intptr_t)box;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGroupBoxSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  NSBox *box = (NSBox *)(intptr_t)handle;
  if (!box) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [box setTitle:nsTitle];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nGroupBoxGetTitle(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSBox *box = (NSBox *)(intptr_t)handle;
  __block NSString *t = @"";
  if (box) {
    osui_on_main(^{ t = [box title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

// The box has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the target.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGroupBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiBoxTarget *target = osui_box_target(handle);
    if (target) target.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nGroupBoxIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiBoxTarget *target = osui_box_target(handle);
    e = target ? target.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGroupBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSBox *box = (NSBox *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nGroupBoxIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSBox *box = (NSBox *)(intptr_t)handle;
  if (!box) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [box isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGroupBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSBox *box = (NSBox *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGroupBoxGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSBox *box = (NSBox *)(intptr_t)handle;
  if (box) {
    osui_on_main(^{ frame = [box frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

