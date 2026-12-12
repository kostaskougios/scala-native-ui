// Collapsible / disclosure section — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Collapsible / disclosure section
//
// A section is a container whose children are shown when the section is
// expanded and hidden when it is collapsed. AppKit has no standalone expander
// control, so the bridge builds one as a composite — the same shape the rating
// control uses: a plain NSView carrying a header NSButton (a disclosure
// chevron beside the title) on top, with the children adopted as the view's
// subviews.
//
// The header click flips the expanded state and fires the toggle event the
// check box / switch / radio share (the g_toggles registration table,
// osui_fire_toggle and ToggleCallback), because an expand / collapse is
// exactly that: a two-state toggle. Expanded maps to On, collapsed to Off.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC), so the view and its target outlive every
// call that made them.
// ---------------------------------------------------------------------------

/// The header strip's height; the children live below it.
static const CGFloat kOsuiSectionHeaderHeight = 24;

@interface OsuiSectionView : NSView

/// The disclosure header: chevron + title, flipped by a click.
@property(nonatomic, retain) NSButton *header;

/// Whether the children are shown. The section starts expanded.
@property(nonatomic) BOOL userExpanded;

/// The user's enabled intent; the view has no native switch to apply it to.
/// Applied to the header so a disabled section cannot be clicked.
@property(nonatomic) BOOL userEnabled;

@end

@implementation OsuiSectionView

// Releases the disclosure header this view owns. The header carries three
// outstanding retains — the alloc the creation code never dropped, the
// property below and the view hierarchy — and the hierarchy drops its own
// when [super dealloc] runs, so both of the view's own are released here.
// The disposal module releases the view when the section is disposed.
- (void)dealloc {
  [_header release];
  [_header release];
  [super dealloc];
}

// A child created with the section as its parent (osui_attach_view) lands
// here: a child added while the section is collapsed starts hidden, like one
// adopted by nSectionAddChild, so the section's state and its children never
// drift apart.
- (void)addSubview:(NSView *)view {
  [super addSubview:view];
  if (view != self.header && !self.userExpanded) {
    [view setHidden:YES];
  }
}

@end

// Re-lays the header across the top of the section and repaints the chevron
// and the children's visibility from the expanded state. Idempotent, so the
// many callers (create, a programmatic write, a resize, the header click) can
// overlap harmlessly.
static void osui_section_apply(OsuiSectionView *section) {
  NSRect frame = [section frame];
  [section.header setFrame:NSMakeRect(0, frame.size.height - kOsuiSectionHeaderHeight,
                                      frame.size.width, kOsuiSectionHeaderHeight)];
  NSString *symbol = section.userExpanded ? @"chevron.down" : @"chevron.right";
  NSImage *chevron = [NSImage imageWithSystemSymbolName:symbol accessibilityDescription:nil];
  if (chevron) [section.header setImage:chevron];
  for (NSView *view in [section subviews]) {
    if (view == section.header) continue;
    [view setHidden:!section.userExpanded];
  }
}

@interface OsuiSectionTarget : NSObject
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h;
-(void)fire:(id)sender;
@end

@implementation OsuiSectionTarget

-(instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
  }
  return self;
}

// AppKit calls this when the user clicks the disclosure header: flip the
// expanded state, re-apply the section, and report the move through the check
// box's toggle dispatch. Unlike the switch — whose control holds the state and
// whose action only reports it — the section view owns the state (it decides
// which children are hidden), so the click handler is what flips it.
-(void)fire:(id)sender {
  (void)sender;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)self->handle;
  if (!section) return;
  BOOL was = section.userExpanded;
  section.userExpanded = !was;
  osui_section_apply(section);
  osui_fire_toggle(
      self->handle,
      was ? 1 : 0,
      section.userExpanded ? 1 : 0);
}

@end

// ---------------------------------------------------------------------------
// Collapsible / disclosure section JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSectionCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring title, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsTitle = osui_nsstring(env, title, "");
  id parentView = (id)(intptr_t)parent;
  __block OsuiSectionView *section = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      section = [[OsuiSectionView alloc] initWithFrame:frame];
      section.userExpanded = YES;
      section.userEnabled = YES;

      // The disclosure header: a borderless button carrying the chevron and
      // the title, left-aligned — the look of a real disclosure header.
      NSButton *header = [[NSButton alloc] initWithFrame:NSZeroRect];
      [header setTitle:nsTitle];
      [header setBordered:NO];
      [header setImagePosition:NSImageLeft];
      [header setAlignment:NSTextAlignmentLeft];
      section.header = header;

      OsuiSectionTarget *target = [[OsuiSectionTarget alloc]
          initWithHandle:(jlong)(intptr_t)section];
      [header setTarget:target];
      [header setAction:@selector(fire:)];
      [section addSubview:header];

      osui_section_apply(section);
      osui_attach_view(parentView, section);
    }
  });
  return (jlong)(intptr_t)section;
}

// The section's title is the text shown in its disclosure header; a write is
// silent, like every other programmatic write.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  if (!section) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [section.header setTitle:nsTitle];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nSectionGetTitle(JNIEnv *env, jobject thiz,
    jlong handle) {
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  __block NSString *t = @"";
  if (section) {
    osui_on_main(^{ t = [section.header title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

// A programmatic write is silent — it re-applies the section (chevron and
// children) without firing the event; the next real header click reports the
// state the section actually held.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetExpanded(JNIEnv *env, jobject thiz,
    jlong handle, jboolean expanded) {
  (void)env;
  (void)thiz;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  if (!section) return;
  osui_on_main(^{
    section.userExpanded = (expanded ? YES : NO);
    osui_section_apply(section);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSectionIsExpanded(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  osui_on_main(^{
    e = section ? section.userExpanded : YES;
  });
  return (jboolean)e;
}

// The view has no native enabled state (it is an NSView, not an NSControl), so
// `enabled` is the user intent remembered on the view — and applied to the
// header, so a disabled section cannot be clicked.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  (void)thiz;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  if (!section) return;
  osui_on_main(^{
    section.userEnabled = (enabled ? YES : NO);
    [section.header setEnabled:section.userEnabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSectionIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  osui_on_main(^{
    e = section ? section.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  if (!section) return;
  osui_on_main(^{
    [section setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSectionIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  if (!section) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [section isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  if (!section) return;
  osui_on_main(^{
    [section setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
    // The header stays pinned to the top of the section across a resize.
    osui_section_apply(section);
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  if (section) {
    osui_on_main(^{ frame = [section frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// Parents `child` into the section: detach it from any previous parent and
// adopt it as a subview. A child added while the section is collapsed starts
// hidden (the view's addSubview: override does that), so a child created in
// one container can be moved into a collapsed section and stay collapsed.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!section || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      [view removeFromSuperview];
      [section addSubview:view];
    }
  });
}

// Detaches `child` from the section, if it is a child. The child view is left
// alive (this module never releases views); the section simply stops showing
// it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!section || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([view superview] != section) return;   // not a child
      [view removeFromSuperview];
    }
  });
}

// ---------------------------------------------------------------------------
// Collapsible / disclosure section: Scala toggle callback registration
// ---------------------------------------------------------------------------
// Shares the check box's registration table and ToggleCallback contract: a
// section reports the same ToggleEvent (expanded = On, collapsed = Off), so it
// routes through the same dispatch. At most one registration per native
// handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetStateChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_toggleCount; i++) {
    if (g_toggles[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_toggles[slot].callback) (*env)->DeleteGlobalRef(env, g_toggles[slot].callback);
      if (g_toggles[slot].cls)      (*env)->DeleteGlobalRef(env, g_toggles[slot].cls);
      if (slot != g_toggleCount - 1) g_toggles[slot] = g_toggles[g_toggleCount - 1];
      memset(&g_toggles[g_toggleCount - 1], 0, sizeof(OsuiToggleReg));
      g_toggleCount--;
    }
  } else {
    if (slot < 0) {
      if (g_toggleCount == g_toggleCap) {
        int newCap = g_toggleCap ? g_toggleCap * 2 : 16;
        OsuiToggleReg *grown = (OsuiToggleReg *)realloc(g_toggles,
            (size_t)newCap * sizeof(OsuiToggleReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_toggles   = grown;
        g_toggleCap = newCap;
      }
      slot = g_toggleCount++;
      memset(&g_toggles[slot], 0, sizeof(OsuiToggleReg));
    }
    if (g_toggles[slot].callback) (*env)->DeleteGlobalRef(env, g_toggles[slot].callback);
    if (g_toggles[slot].cls)      (*env)->DeleteGlobalRef(env, g_toggles[slot].cls);
    g_toggles[slot].handle   = handle;
    g_toggles[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_toggles[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: toggle a section as if the user clicked its header.
//
// This sends the header's real action to its real target — the same method
// AppKit sends when the user clicks it, which flips the state, re-applies the
// section and reports the move — so registration and dispatch are genuinely
// exercised. The whole path is synchronous, so the caller observes the event
// before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSectionToggle(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  OsuiSectionView *section = (OsuiSectionView *)(intptr_t)handle;
  if (!section) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiSectionTarget *target = (OsuiSectionTarget *)[section.header target];
      if (![target isKindOfClass:[OsuiSectionTarget class]]) return;
      [target fire:section.header];
    }
  });
}