// Font chooser — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Font chooser (font panel + a button that shows the font)
//
// AppKit has no embedded font control: the font chooser is the shared font
// panel, and a change arrives as `changeFont:` propagated up the responder
// chain (carrying the NSFontManager, whose `selectedFont` is the new font).
// The bridge therefore pairs two objects:
//
//   * OsuiFontChooserButton — the visible control. It shows the current family,
//     opens the panel when clicked, and catches `changeFont:` (it conforms to
//     NSFontChanging) to hand the change to its target.
//   * OsuiFontChooserTarget — owns the font (family + size) so the next change
//     can report the font it replaced, and fires the Scala callback.
//
// The font panel is global, so the target reads the new font off the sender's
// `selectedFont` — exactly what a real panel pick delivers. A programmatic
// write updates the remembered font silently, the same way the other controls
// keep their memory in step.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the chooser it
// serves. The button holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

@interface OsuiFontChooserTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h family:(NSString *)f size:(double)s;

/// The font the chooser held before the current change; the change reports it as
/// the replaced font.
@property(nonatomic, copy) NSString *lastFamily;
@property(nonatomic) double lastSize;

/// The button's action: show the chooser's current font in the panel, then open
/// the panel.
- (void)osuiOpenChooser:(id)sender;

/// The real font-change handler: the button's `changeFont:` hands it the sender
/// (the NSFontManager), whose `selectedFont` is the newly picked font. Reports
/// the replaced and the new font, then remembers the new one.
- (void)osuiHandleFontChangeFromManager:(NSFontManager *)manager;
@end

@implementation OsuiFontChooserTarget

- (instancetype)initWithHandle:(jlong)h family:(NSString *)f size:(double)s {
  if (self = [super init]) {
    self->handle = h;
    _lastFamily = [f copy];   // `copy` property: retained for the chooser's lifetime
    _lastSize = s;
  }
  return self;
}

// Releases what the target owns: the remembered family. The disposal module
// releases the target when the font chooser is disposed.
- (void)dealloc {
  [_lastFamily release];
  [super dealloc];
}

- (void)osuiOpenChooser:(id)sender {
  NSFontManager *fm = [NSFontManager sharedFontManager];
  // Show the chooser's current font in the panel before opening it.
  NSFont *widgetFont =
      [fm convertFont:[NSFont systemFontOfSize:(CGFloat)self.lastSize]
             toFamily:self.lastFamily];
  if (widgetFont) [fm setSelectedFont:widgetFont isMultiple:NO];
  [fm orderFrontFontPanel:nil];
}

- (void)osuiHandleFontChangeFromManager:(NSFontManager *)manager {
  NSFont *newFont = manager.selectedFont;
  if (!newFont) return;
  NSString *newFamily = newFont.familyName ?: @"";
  double newSize = newFont.pointSize;
  // The `lastFamily` setter below releases the value it replaces, so `previous`
  // must not be a bare pointer to the ivar: keep a reference that survives for
  // the duration of the fire (the module's MRC rule).
  NSString *previousFamily = self.lastFamily ? [[self.lastFamily copy] autorelease] : @"";
  double previousSize = self.lastSize;
  self.lastFamily = newFamily;
  self.lastSize = newSize;
  NSButton *button = (NSButton *)(intptr_t)self->handle;
  [button setTitle:newFamily];
  osui_fire_font_change(self->handle, previousFamily, previousSize, newFamily, newSize);
}

@end

// The visible control: a button that shows the font, opens the panel when
// clicked, and catches the panel's `changeFont:` to hand it to its target.
@interface OsuiFontChooserButton : NSButton <NSFontChanging>
@end

@implementation OsuiFontChooserButton

- (void)changeFont:(NSFontManager *)sender {
  id target = [self target];
  if ([target isKindOfClass:[OsuiFontChooserTarget class]]) {
    [(OsuiFontChooserTarget *)target osuiHandleFontChangeFromManager:sender];
  }
}

@end

// The target for the font chooser with the given handle, or NULL. Must be
// called on the main thread (the dictionary is main-thread only), which is
// always the case inside an osui_on_main block.
static OsuiFontChooserTarget *osui_font_target(jlong handle) {
  if (!g_fontTargets) return NULL;
  OsuiFontChooserTarget *t = g_fontTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiFontChooserTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Font chooser JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFontChooserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSButton *chooser = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      // The chooser starts with the app's current font — the font the panel
      // would show — which is nil before anything has set one.
      NSFontManager *fm = [NSFontManager sharedFontManager];
      NSFont *initial = fm.selectedFont;
      NSString *family = initial ? (initial.familyName ?: @"") : @"";
      double size = initial ? initial.pointSize : 0.0;

      OsuiFontChooserButton *button = [[OsuiFontChooserButton alloc] initWithFrame:frame];
      [button setTitle:family];
      OsuiFontChooserTarget *target = [[OsuiFontChooserTarget alloc]
          initWithHandle:(jlong)(intptr_t)button family:family size:size];
      [button setTarget:target];
      [button setAction:@selector(osuiOpenChooser:)];

      if (!g_fontTargets) g_fontTargets = [[NSMutableDictionary alloc] init];
      g_fontTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)button]] = target;

      osui_attach_view(parentView, button);
      chooser = button;
    }
  });
  return (jlong)(intptr_t)chooser;
}

// A programmatic write is silent (the panel is not involved), but the remembered
// font still has to follow the control or the next user change would report a
// stale "old".
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetFamily(JNIEnv *env, jobject thiz,
    jlong handle, jstring family) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsFamily = osui_nsstring(env, family, "");
  osui_on_main(^{
    OsuiFontChooserTarget *target = osui_font_target(handle);
    if (!target) return;
    target.lastFamily = nsFamily;
    NSButton *button = (NSButton *)(intptr_t)handle;
    [button setTitle:nsFamily];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nFontChooserGetFamily(JNIEnv *env,
    jobject thiz, jlong handle) {
  __block NSString *family = @"";
  osui_on_main(^{
    OsuiFontChooserTarget *target = osui_font_target(handle);
    if (target) family = target.lastFamily;
  });
  if (!family) family = @"";
  return (*env)->NewStringUTF(env, [family UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetFontSize(JNIEnv *env,
    jobject thiz, jlong handle, jdouble size) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiFontChooserTarget *target = osui_font_target(handle);
    if (target) target.lastSize = (double)size;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nFontChooserGetFontSize(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block double size = 0.0;
  osui_on_main(^{
    OsuiFontChooserTarget *target = osui_font_target(handle);
    if (target) size = target.lastSize;
  });
  return (jdouble)size;
}

// The chooser is a button, i.e. an NSControl, so it carries its own enabled
// switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  (void)env;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFontChooserIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [button isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFontChooserIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [button isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (button) {
    osui_on_main(^{ frame = [button frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Font chooser: Scala font-change callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetFontChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_fontCount; i++) {
    if (g_fonts[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_fonts[slot].callback) (*env)->DeleteGlobalRef(env, g_fonts[slot].callback);
      if (g_fonts[slot].cls)      (*env)->DeleteGlobalRef(env, g_fonts[slot].cls);
      if (slot != g_fontCount - 1) g_fonts[slot] = g_fonts[g_fontCount - 1];
      memset(&g_fonts[g_fontCount - 1], 0, sizeof(OsuiFontReg));
      g_fontCount--;
    }
  } else {
    if (slot < 0) {
      if (g_fontCount == g_fontCap) {
        int newCap = g_fontCap ? g_fontCap * 2 : 16;
        OsuiFontReg *grown = (OsuiFontReg *)realloc(g_fonts,
            (size_t)newCap * sizeof(OsuiFontReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_fonts   = grown;
        g_fontCap = newCap;
      }
      slot = g_fontCount++;
      memset(&g_fonts[slot], 0, sizeof(OsuiFontReg));
    }
    if (g_fonts[slot].callback) (*env)->DeleteGlobalRef(env, g_fonts[slot].callback);
    if (g_fonts[slot].cls)      (*env)->DeleteGlobalRef(env, g_fonts[slot].cls);
    g_fonts[slot].handle   = handle;
    g_fonts[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_fonts[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: change the font as if the user picked it.
//
// This sets the font the panel would show (the global selected font) and then
// sends the real change handler the real sender it would receive — the same
// path a panel pick takes — so registration and dispatch are genuinely
// exercised. The whole path is synchronous, so the caller observes the event
// before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateFontChooserChange(JNIEnv *env,
    jobject thiz, jlong handle, jstring family, jdouble size) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsFamily = osui_nsstring(env, family, "");
  osui_on_main(^{
    @autoreleasepool {
      OsuiFontChooserTarget *target = osui_font_target(handle);
      if (!target) return;
      NSFontManager *fm = [NSFontManager sharedFontManager];
      NSFont *newFont =
          [fm convertFont:[NSFont systemFontOfSize:(CGFloat)size] toFamily:nsFamily];
      if (newFont) [fm setSelectedFont:newFont isMultiple:NO];
      [target osuiHandleFontChangeFromManager:fm];
    }
  });
}

// ---------------------------------------------------------------------------
// Font chooser: open the toolkit's font chooser.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserShowChooser(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiFontChooserTarget *target = osui_font_target(handle);
    if (!target) return;
    [target osuiOpenChooser:nil];
  });
}

