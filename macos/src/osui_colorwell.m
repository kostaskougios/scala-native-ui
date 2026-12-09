// Colour well — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Colour well (NSColorWell)
//
// A colour well reports colour changes through its target/action mechanism,
// exactly like the slider, spin box and date picker: AppKit sends the action
// when the user changes the colour, and never for a programmatic `setColor:`
// (verified with a standalone probe). The bridge therefore keeps an
// OsuiColorWellTarget as the control's action target; its `osuiColorWellAction:`
// is the real AppKit action method, and it remembers the last colour so the
// event can carry both the replaced and the new one. Programmatic writes update
// that memory silently.
//
// The colour is carried as its sRGB components (red, green, blue, alpha), each
// in the 0.0-1.0 range; they round-trip exactly (verified with a standalone
// probe). The colour-change dispatch (the g_colors registration table and
// osui_fire_color_change) is separate from the other dispatches because the
// payload is two colours, each a 4-component array.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the well it
// serves. The control holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

// Build an sRGB NSColor from components (each 0.0-1.0).
static NSColor *osui_color_from_components(double r, double g, double b, double a) {
  return [NSColor colorWithSRGBRed:(CGFloat)r green:(CGFloat)g blue:(CGFloat)b alpha:(CGFloat)a];
}

// Read a colour's sRGB components into out[0..3] = {r, g, b, a}, converting from
// another space if needed. A nil colour reads as opaque black.
static void osui_components_from_color(NSColor *color, double out[4]) {
  out[0] = 0.0; out[1] = 0.0; out[2] = 0.0; out[3] = 1.0;
  if (!color) return;
  NSColor *srgb = [color colorUsingColorSpace:[NSColorSpace sRGBColorSpace]];
  if (!srgb) return;
  CGFloat r, g, b, a;
  [srgb getRed:&r green:&g blue:&b alpha:&a];
  out[0] = (double)r; out[1] = (double)g; out[2] = (double)b; out[3] = (double)a;
}

@interface OsuiColorWellTarget : NSObject
{
  jlong handle;
  double last[4];   // {r, g, b, a} the well held before the current change
}

- (instancetype)initWithHandle:(jlong)h color:(NSColor *)c;

/// The real AppKit action method: sent by AppKit when the user changes the
/// colour. Reports the replaced and the new colour, then remembers the new one.
- (void)osuiColorWellAction:(NSColorWell *)sender;

/// Re-sync the remembered colour to the well's current colour (a programmatic
/// write must not be reported as a user change, but the memory still follows).
- (void)osuiRememberColorFromWell:(NSColorWell *)well;
@end

@implementation OsuiColorWellTarget

- (instancetype)initWithHandle:(jlong)h color:(NSColor *)c {
  if (self = [super init]) {
    self->handle = h;
    osui_components_from_color(c, self->last);
  }
  return self;
}

- (void)osuiColorWellAction:(NSColorWell *)sender {
  double cur[4];
  osui_components_from_color(sender.color, cur);
  osui_fire_color_change(self->handle,
      self->last[0], self->last[1], self->last[2], self->last[3],
      cur[0], cur[1], cur[2], cur[3]);
  self->last[0] = cur[0];
  self->last[1] = cur[1];
  self->last[2] = cur[2];
  self->last[3] = cur[3];
}

- (void)osuiRememberColorFromWell:(NSColorWell *)well {
  osui_components_from_color(well.color, self->last);
}

@end

// The target for the colour well with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiColorWellTarget *osui_color_target(jlong handle) {
  if (!g_colorTargets) return NULL;
  OsuiColorWellTarget *t = g_colorTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiColorWellTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Colour well JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nColorWellCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSColorWell *well = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      well = [[NSColorWell alloc] initWithFrame:frame];
      OsuiColorWellTarget *target = [[OsuiColorWellTarget alloc]
          initWithHandle:(jlong)(intptr_t)well color:well.color];
      [well setTarget:target];
      [well setAction:@selector(osuiColorWellAction:)];

      if (!g_colorTargets) g_colorTargets = [[NSMutableDictionary alloc] init];
      g_colorTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)well]] = target;

      osui_attach_view(parentView, well);
    }
  });
  return (jlong)(intptr_t)well;
}

// A programmatic write is silent (AppKit sends no action for it), but the
// remembered colour still has to follow the control or the next user change
// would report a stale "old".
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellSetColor(JNIEnv *env, jobject thiz,
    jlong handle, jdouble red, jdouble green, jdouble blue, jdouble alpha) {
  (void)thiz;
  osui_store_vm(env);
  NSColorWell *well = (NSColorWell *)(intptr_t)handle;
  if (!well) return;
  osui_on_main(^{
    well.color = osui_color_from_components((double)red, (double)green,
        (double)blue, (double)alpha);
    OsuiColorWellTarget *target = osui_color_target(handle);
    if (target) [target osuiRememberColorFromWell:well];
  });
}

// Writes {red, green, blue, alpha} into the supplied 4-element jdoubleArray.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellGetColor(JNIEnv *env, jobject thiz,
    jlong handle, jdoubleArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block double r = 0.0, g = 0.0, b = 0.0, a = 1.0;
  NSColorWell *well = (NSColorWell *)(intptr_t)handle;
  if (well) {
    osui_on_main(^{
      double buf[4];
      osui_components_from_color(well.color, buf);
      r = buf[0]; g = buf[1]; b = buf[2]; a = buf[3];
    });
  }

  jdouble outBuf[4] = {r, g, b, a};
  (*env)->SetDoubleArrayRegion(env, out, 0, 4, outBuf);
}

// The well is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSColorWell *well = (NSColorWell *)(intptr_t)handle;
  if (!well) return;
  osui_on_main(^{
    [well setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nColorWellIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSColorWell *well = (NSColorWell *)(intptr_t)handle;
  if (!well) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [well isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSColorWell *well = (NSColorWell *)(intptr_t)handle;
  if (!well) return;
  osui_on_main(^{
    [well setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nColorWellIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSColorWell *well = (NSColorWell *)(intptr_t)handle;
  if (!well) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [well isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSColorWell *well = (NSColorWell *)(intptr_t)handle;
  if (!well) return;
  osui_on_main(^{
    [well setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSColorWell *well = (NSColorWell *)(intptr_t)handle;
  if (well) {
    osui_on_main(^{ frame = [well frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Colour well: Scala colour-change callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellSetColorChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_colorCount; i++) {
    if (g_colors[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_colors[slot].callback) (*env)->DeleteGlobalRef(env, g_colors[slot].callback);
      if (g_colors[slot].cls)      (*env)->DeleteGlobalRef(env, g_colors[slot].cls);
      if (slot != g_colorCount - 1) g_colors[slot] = g_colors[g_colorCount - 1];
      memset(&g_colors[g_colorCount - 1], 0, sizeof(OsuiColorReg));
      g_colorCount--;
    }
  } else {
    if (slot < 0) {
      if (g_colorCount == g_colorCap) {
        int newCap = g_colorCap ? g_colorCap * 2 : 16;
        OsuiColorReg *grown = (OsuiColorReg *)realloc(g_colors,
            (size_t)newCap * sizeof(OsuiColorReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_colors   = grown;
        g_colorCap = newCap;
      }
      slot = g_colorCount++;
      memset(&g_colors[slot], 0, sizeof(OsuiColorReg));
    }
    if (g_colors[slot].callback) (*env)->DeleteGlobalRef(env, g_colors[slot].callback);
    if (g_colors[slot].cls)      (*env)->DeleteGlobalRef(env, g_colors[slot].cls);
    g_colors[slot].handle   = handle;
    g_colors[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_colors[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: change the colour as if the user picked it.
//
// This sets the colour through the real control and then sends the control's
// real action to its real target — the same method AppKit sends when the user
// changes the colour — so registration and dispatch are genuinely exercised.
// The whole path is synchronous, so the caller observes the event before this
// function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateColorWellChange(JNIEnv *env,
    jobject thiz, jlong handle, jdouble red, jdouble green, jdouble blue, jdouble alpha) {
  (void)thiz;
  osui_store_vm(env);
  NSColorWell *well = (NSColorWell *)(intptr_t)handle;
  if (!well) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiColorWellTarget *target = osui_color_target(handle);
      if (!target) return;
      well.color = osui_color_from_components((double)red, (double)green,
          (double)blue, (double)alpha);
      [target osuiColorWellAction:well];
    }
  });
}

