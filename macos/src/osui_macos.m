/*
 * osui macOS native module — AppKit (Objective-C) implementation of the
 * JNI functions declared in osui_jni.h.
 *
 * Threading model
 * ---------------
 * AppKit is not thread-safe. UI objects must be created and used from the
 * main thread. The JVM's own `main` thread is NOT AppKit's main thread
 * (`pthread_main_np()` returns 0), but GCD's main dispatch queue can still
 * service blocks from it via `dispatch_sync_f`.
 *
 * We therefore marshal every AppKit call through `dispatch_sync_f` onto the
 * main dispatch queue. This is safe whether or not a run loop is running:
 * the main queue is serviced by the main thread's run loop when one is active,
 * or by the main thread when it is idle.
 *
 * For interactive examples, `nRunLoop` starts `[NSApp run]` on the main
 * thread so the window stays open and events are delivered.
 *
 * Native handles are Objective-C object pointers stored as `jlong`.
 *
 * Events
 * ------
 * Each button installs an `OsuiButtonTarget` as its AppKit action target. A
 * click calls `osui_fire_click`, which looks up the registered Scala callback
 * for that handle and invokes it on the current (main) thread via JNI.
 */

#import <Cocoa/Cocoa.h>
#import <jni.h>
#import <pthread.h>
#import <dispatch/dispatch.h>

// ---------------------------------------------------------------------------
// Global state
// ---------------------------------------------------------------------------
static JavaVM *g_vm = NULL;
static jmethodID g_actionCbMethod = NULL;   // ActionCallback.onClick(J)V

typedef struct {
  jlong  handle;
  jobject callback;   // JNI global ref
} OsuiButtonReg;

#define OSUI_MAX_BUTTONS 256
static OsuiButtonReg g_buttons[OSUI_MAX_BUTTONS];
static int           g_buttonCount = 0;
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;

static void osui_store_vm(JNIEnv *env) {
  (*env)->GetJavaVM(env, &g_vm);
}

// Run a block on the AppKit main thread synchronously.
// dispatch_sync with an Objective-C block is safe from the JVM main thread.
static void osui_on_main(void (^block)(void)) {
  if ([NSThread isMainThread]) {
    block();
  } else {
    dispatch_sync(dispatch_get_main_queue(), block);
  }
}

// ---------------------------------------------------------------------------
// Click dispatcher
// ---------------------------------------------------------------------------
static void osui_fire_click(jlong handle) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_buttonCount; i++) {
    if (g_buttons[i].handle == handle) { cb = g_buttons[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL || g_actionCbMethod == NULL) return;

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  (*je)->CallVoidMethod(je, cb, g_actionCbMethod, (jlong)handle);
  if ((*je)->ExceptionCheck(je)) {
    (*je)->ExceptionDescribe(je);
    (*je)->ExceptionClear(je);
  }
  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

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
// Application lifecycle
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nAppStart(JNIEnv *env, jobject thiz) {
  osui_store_vm(env);
  __block NSApplication *app = nil;
  osui_on_main(^{
    @autoreleasepool {
      app = [NSApplication sharedApplication];
      [app setActivationPolicy:NSApplicationActivationPolicyRegular];
    }
  });
  return (jlong)(intptr_t)app;
}

// Block the current (main) thread running the AppKit event loop.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRunLoop(JNIEnv *env, jobject thiz) {
  (void)env;
  (void)thiz;
  @autoreleasepool {
    [NSApp run];
  }
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAppStop(JNIEnv *env, jobject thiz) {
  osui_on_main(^{
    @autoreleasepool {
      [NSApp stop:nil];
    }
  });
}

// ---------------------------------------------------------------------------
// Window
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nWindowCreate(JNIEnv *env, jobject thiz,
    jstring title, jint x, jint y, jint w, jint h) {
  osui_store_vm(env);
  const char *cTitle = title ? (*env)->GetStringUTFChars(env, title, NULL) : "Window";
  __block NSWindow *win = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSString *nsTitle = [NSString stringWithUTF8String:cTitle];
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      NSWindowStyleMask style = NSWindowStyleMaskTitled |
                               NSWindowStyleMaskClosable |
                               NSWindowStyleMaskMiniaturizable |
                               NSWindowStyleMaskResizable;
      win = [[NSWindow alloc] initWithContentRect:frame
                                        styleMask:style
                                          backing:NSBackingStoreBuffered
                                            defer:NO];
      [win setTitle:nsTitle];
    }
  });
  if (title) (*env)->ReleaseStringUTFChars(env, title, cTitle);
  return (jlong)(intptr_t)win;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowOpen(JNIEnv *env, jobject thiz, jlong handle) {
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      [win makeKeyAndOrderFront:nil];
      [win center];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowClose(JNIEnv *env, jobject thiz, jlong handle) {
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      [win close];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  const char *cTitle = title ? (*env)->GetStringUTFChars(env, title, NULL) : "";
  osui_on_main(^{
    [win setTitle:[NSString stringWithUTF8String:cTitle]];
  });
  if (title) (*env)->ReleaseStringUTFChars(env, title, cTitle);
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nWindowTitle(JNIEnv *env, jobject thiz, jlong handle) {
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  __block NSString *t = @"";
  osui_on_main(^{
    t = [win title];
  });
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowShow(JNIEnv *env, jobject thiz, jlong handle) {
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      [win orderFront:nil];
    }
  });
}

// ---------------------------------------------------------------------------
// Button
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nButtonCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring title, jint x, jint y, jint w, jint h) {
  osui_store_vm(env);
  const char *cTitle = title ? (*env)->GetStringUTFChars(env, title, NULL) : "Button";
  NSWindow *parentWindow = (NSWindow *)(intptr_t)parent;
  __block NSButton *btn = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSString *nsTitle = [NSString stringWithUTF8String:cTitle];
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      btn = [[NSButton alloc] initWithFrame:frame];
      [btn setTitle:nsTitle];
      [btn setBezelStyle:NSBezelStyleRounded];
      OsuiButtonTarget *target = [[OsuiButtonTarget alloc]
          initWithHandle:(jlong)(intptr_t)btn];
      [btn setTarget:target];
      [btn setAction:@selector(fire:)];
      if (parentWindow) {
        [parentWindow setContentView:btn];
      }
    }
  });
  if (title) (*env)->ReleaseStringUTFChars(env, title, cTitle);
  return (jlong)(intptr_t)btn;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  const char *cTitle = title ? (*env)->GetStringUTFChars(env, title, NULL) : "";
  osui_on_main(^{
    [btn setTitle:[NSString stringWithUTF8String:cTitle]];
  });
  if (title) (*env)->ReleaseStringUTFChars(env, title, cTitle);
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nButtonGetTitle(JNIEnv *env, jobject thiz, jlong handle) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  __block NSString *t = @"";
  osui_on_main(^{
    t = [btn title];
  });
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  osui_on_main(^{
    [btn setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nButtonIsEnabled(JNIEnv *env, jobject thiz, jlong handle) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  __block BOOL e = YES;
  osui_on_main(^{
    e = [btn isEnabled];
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  osui_on_main(^{
    [btn setHidden:!(BOOL)visible];
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSButton *btn = (NSButton *)(intptr_t)handle;
  osui_on_main(^{
    [btn setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// ---------------------------------------------------------------------------
// Event callback registration
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSetActionCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback) {
  osui_store_vm(env);
  if (g_actionCbMethod == NULL) {
    jclass cbClass = (*env)->FindClass(env, "osui/macos/ActionCallback");
    g_actionCbMethod = (*env)->GetMethodID(env, cbClass, "onClick", "(J)V");
  }
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_buttonCount; i++) {
    if (g_buttons[i].handle == handle) {
      if (g_buttons[i].callback) (*env)->DeleteGlobalRef(env, g_buttons[i].callback);
      g_buttons[i].callback = NULL;
      g_buttonCount--;
      for (int j = i; j < g_buttonCount; j++) g_buttons[j] = g_buttons[j + 1];
      break;
    }
  }
  if (callback != NULL) {
    g_buttons[g_buttonCount].handle = handle;
    g_buttons[g_buttonCount].callback = (*env)->NewGlobalRef(env, callback);
    g_buttonCount++;
  }
  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: fire a click on the main queue as if the user clicked.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateClick(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  osui_fire_click(handle);
}