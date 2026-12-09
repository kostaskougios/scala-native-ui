// Button — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// AppKit action target
// ---------------------------------------------------------------------------
@interface OsuiButtonTarget : NSObject
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h;
@end

@implementation OsuiButtonTarget
-(instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) { self->handle = h; }
  return self;
}

-(void)fire:(id)sender {
  (void)sender;
  osui_fire_click(self->handle);
}
@end

// ---------------------------------------------------------------------------
// Button
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nButtonCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring title, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsTitle = osui_nsstring(env, title, "Button");
  id parentView = (id)(intptr_t)parent;
  __block NSButton *btn = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      btn = [[NSButton alloc] initWithFrame:frame];
      [btn setTitle:nsTitle];
      [btn setBezelStyle:NSBezelStyleRounded];
      OsuiButtonTarget *target = [[OsuiButtonTarget alloc]
          initWithHandle:(jlong)(intptr_t)btn];
      [btn setTarget:target];
      [btn setAction:@selector(fire:)];

      osui_attach_view(parentView, btn);
    }
  });
  return (jlong)(intptr_t)btn;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  if (!btn) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [btn setTitle:nsTitle];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nButtonGetTitle(JNIEnv *env, jobject thiz, jlong handle) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  __block NSString *t = @"";
  if (btn) {
    osui_on_main(^{ t = [btn title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  if (!btn) return;
  osui_on_main(^{
    [btn setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nButtonIsEnabled(JNIEnv *env, jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSButton *btn = (NSButton *)(intptr_t)handle;
  if (!btn) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [btn isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  if (!btn) return;
  osui_on_main(^{
    [btn setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nButtonIsVisible(JNIEnv *env, jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSButton *btn = (NSButton *)(intptr_t)handle;
  if (!btn) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [btn isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  if (!btn) return;
  osui_on_main(^{
    [btn setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSButton *btn = (NSButton *)(intptr_t)handle;
  if (btn) {
    osui_on_main(^{ frame = [btn frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Action callback registration
// ---------------------------------------------------------------------------
// At most one callback registration per native handle; passing a NULL
// callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSetActionCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  // Locate any existing slot for this handle.
  int slot = -1;
  for (int i = 0; i < g_cbCount; i++) {
    if (g_cbs[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_cbs[slot].callback) (*env)->DeleteGlobalRef(env, g_cbs[slot].callback);
      if (g_cbs[slot].cls)      (*env)->DeleteGlobalRef(env, g_cbs[slot].cls);
      if (slot != g_cbCount - 1) g_cbs[slot] = g_cbs[g_cbCount - 1];
      memset(&g_cbs[g_cbCount - 1], 0, sizeof(OsuiCallbackReg));
      g_cbCount--;
    }
  } else {
    if (slot < 0) {
      if (g_cbCount == g_cbCap) {
        int newCap = g_cbCap ? g_cbCap * 2 : 32;
        OsuiCallbackReg *grown = (OsuiCallbackReg *)realloc(g_cbs,
            (size_t)newCap * sizeof(OsuiCallbackReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_cbs   = grown;
        g_cbCap = newCap;
      }
      slot = g_cbCount++;
      memset(&g_cbs[slot], 0, sizeof(OsuiCallbackReg));
    }
    if (g_cbs[slot].callback) (*env)->DeleteGlobalRef(env, g_cbs[slot].callback);
    if (g_cbs[slot].cls)      (*env)->DeleteGlobalRef(env, g_cbs[slot].cls);
    g_cbs[slot].handle   = handle;
    g_cbs[slot].callback = (*env)->NewGlobalRef(env, callback);
    // Remember the runtime class so method lookup is never ambiguous.
    g_cbs[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: fire a click as if the user clicked the button.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateClick(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  osui_fire_click(handle);
}
