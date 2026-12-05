/*
 * osui macOS native module — AppKit (Objective-C) implementation of the
 * JNI functions declared in osui_jni.h.
 *
 * Threading model
 * ---------------
 * AppKit is not thread-safe: UI objects must be created and used from the
 * main thread, and its event loop may only be entered on the process main
 * thread (`pthread_main_np()`).
 *
 * On modern JDKs the Java `main` method executes on a *spawned* thread rather
 * than the process main thread. Two consequences:
 *   1. Every widget call is marshalled onto GCD's main dispatch queue.
 *   2. The event pump is posted to the main queue as well, and the calling
 *      thread parks until the pump stops. Entering `[NSApp run]` directly from
 *      the JVM thread traps with EXC_BREAKPOINT in `NSUpdateCycleInitialize`.
 *
 * Native handles are Objective-C object pointers stored as `jlong`.
 *
 * Events
 * ------
 * Each button installs an `OsuiButtonTarget` as its AppKit action target; a
 * click calls `osui_fire_click`, which looks up the Scala callback registered
 * for that handle and invokes `onClick(jlong)` with the same handle value.
 *
 * Each window installs an `OsuiWindowDelegate` so Scala can learn when the
 * user closes the window (close button, ⌘W).
 */

#import <Cocoa/Cocoa.h>
#import <jni.h>
#import <pthread.h>
#import <dispatch/dispatch.h>
#import <stdlib.h>
#import <string.h>
#import <unistd.h>

// ---------------------------------------------------------------------------
// Global state
// ---------------------------------------------------------------------------
static JavaVM *g_vm = NULL;
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;

typedef struct {
  jlong  handle;      // native widget handle
  jclass cls;         // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiCallbackReg;

static OsuiCallbackReg *g_cbs = NULL;   // action callbacks, per button
static int g_cbCount = 0;
static int g_cbCap   = 0;

typedef struct {
  jlong   handle;     // native window handle
  jobject callback;   // JNI global ref
} OsuiCloseReg;

static OsuiCloseReg *g_closes = NULL;   // close callbacks, per window
static int g_closeCount = 0;
static int g_closeCap   = 0;

static volatile int g_loopRunning = 0;   // 1 while the event pump is live
static volatile int g_loopEntered = 0;   // 1 once the pump has started

static void osui_store_vm(JNIEnv *env) {
  (*env)->GetJavaVM(env, &g_vm);
}

// Run a block on the AppKit main thread synchronously.
static void osui_on_main(void (^block)(void)) {
  if ([NSThread isMainThread]) {
    block();
  } else {
    dispatch_sync(dispatch_get_main_queue(), block);
  }
}

// Safe jstring -> NSString conversion with a fallback for NULL.
static NSString *osui_nsstring(JNIEnv *env, jstring s, const char *fallback) {
  if (!s) return [NSString stringWithUTF8String:fallback];
  const char *c = (*env)->GetStringUTFChars(env, s, NULL);
  if (!c) return [NSString stringWithUTF8String:fallback];
  NSString *out = [NSString stringWithUTF8String:c];
  (*env)->ReleaseStringUTFChars(env, s, c);
  return out ? out : [NSString stringWithUTF8String:fallback];
}

// ---------------------------------------------------------------------------
// View helpers shared by every widget
// ---------------------------------------------------------------------------
// Attach `view` to the window's content view, or make it the content view when
// the window has none yet. This lets several widgets coexist in one window.
static void osui_attach_view(NSWindow *win, NSView *view) {
  if (!win || !view) return;
  NSView *content = [win contentView];
  if (content && ![content isKindOfClass:[NSControl class]]) {
    [content addSubview:view];
  } else {
    [win setContentView:view];
  }
}

// osui.common.Alignment jniValue -> NSTextAlignment
static NSTextAlignment osui_ns_text_alignment(jint alignment) {
  switch (alignment) {
    case 1: return NSTextAlignmentCenter;
    case 2: return NSTextAlignmentRight;
    default: return NSTextAlignmentLeft;
  }
}

// NSTextAlignment -> osui.common.Alignment jniValue
static jint osui_jni_text_alignment(NSTextAlignment alignment) {
  switch (alignment) {
    case NSTextAlignmentCenter: return 1;
    case NSTextAlignmentRight: return 2;
    default: return 0;
  }
}

// ---------------------------------------------------------------------------
// Action (click) dispatch
// ---------------------------------------------------------------------------
static void osui_fire_click(jlong handle) {
  if (g_vm == NULL) return;

  jclass  cls = NULL;
  jobject cb  = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_cbCount; i++) {
    if (g_cbs[i].handle == handle) {
      cls = g_cbs[i].cls;
      cb  = g_cbs[i].callback;
      break;
    }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID actionMethod = NULL;   // ActionCallback.onClick(J)V
  if (actionMethod == NULL) {
    jclass decl = cls ? cls : (*je)->FindClass(je, "osui/macos/ActionCallback");
    if (decl) actionMethod = (*je)->GetMethodID(je, decl, "onClick", "(J)V");
  }

  if (actionMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, actionMethod, (jlong)handle);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Window close dispatch
// ---------------------------------------------------------------------------
static void osui_fire_close(jlong handle) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_closeCount; i++) {
    if (g_closes[i].handle == handle) { cb = g_closes[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID closeMethod = NULL;    // WindowCloseCallback.onClose()V
  if (closeMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/WindowCloseCallback");
    if (decl) closeMethod = (*je)->GetMethodID(je, decl, "onClose", "()V");
  }

  if (closeMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, closeMethod);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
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
// AppKit window delegate — forwards window closure to Scala
// ---------------------------------------------------------------------------
@interface OsuiWindowDelegate : NSObject <NSWindowDelegate>
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h;
@end

@implementation OsuiWindowDelegate
-(instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) { self->handle = h; }
  return self;
}

// Called when the user asks to close (close button / ⌘W).
-(BOOL)windowShouldClose:(NSWindow *)sender {
  (void)sender;
  osui_fire_close(self->handle);
  return YES;
}
@end

// ---------------------------------------------------------------------------
// Application lifecycle
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nAppStart(JNIEnv *env, jobject thiz) {
  (void)thiz;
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

// ---------------------------------------------------------------------------
// Event pump
//
// A timed polling loop rather than `[NSApp run]`: it drains the event queue
// while `g_loopRunning` is set, and it can be entered from whichever thread
// the bootstrap decided is appropriate.
// ---------------------------------------------------------------------------
static void osui_event_pump(void *unused) {
  (void)unused;
  g_loopEntered = 1;
  @autoreleasepool {
    while (g_loopRunning) {
      NSEvent *evt = [NSApp nextEventMatchingMask:NSEventMaskAny
                                        untilDate:[NSDate dateWithTimeIntervalSinceNow:0.02]
                                           inMode:NSDefaultRunLoopMode
                                          dequeue:YES];
      if (evt != nil) {
        [NSApp sendEvent:evt];
      } else {
        usleep(2000);   // idle briefly so the pump keeps CPU flat
      }
    }
  }
}

// Run the AppKit event loop, blocking the caller until nAppStop is called.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRunLoop(JNIEnv *env, jobject thiz) {
  (void)env;
  (void)thiz;

  g_loopRunning = 1;
  g_loopEntered = 0;

  if (pthread_main_np()) {
    // Already the process main thread: pump events directly.
    osui_event_pump(NULL);
    g_loopRunning = 0;
    return;
  }

  // The JVM thread is not the process main thread. Post the pump to the main
  // queue (serviced by the idle process main thread) and park here so the
  // caller does not return and race the loop.
  dispatch_async_f(dispatch_get_main_queue(), NULL, osui_event_pump);

  while (!g_loopEntered && g_loopRunning) {
    usleep(1000);
  }
  while (g_loopRunning) {
    usleep(2000);
  }
}

// Stops [NSApp] without blocking on the main queue (avoids any chance of
// deadlocking against the event pump).
static void osui_app_stop(void *unused) {
  (void)unused;
  @autoreleasepool {
    [NSApp stop:nil];
  }
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAppStop(JNIEnv *env, jobject thiz) {
  (void)env;
  (void)thiz;
  // Clearing the flag unwinds the event pump.
  g_loopRunning = 0;
  dispatch_async_f(dispatch_get_main_queue(), NULL, osui_app_stop);
}

// ---------------------------------------------------------------------------
// Window
// ---------------------------------------------------------------------------
// The window's contentView is a plain NSView "container" so several widgets can
// live inside one window instead of replacing each other.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nWindowCreate(JNIEnv *env, jobject thiz,
    jstring title, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsTitle = osui_nsstring(env, title, "Window");
  __block NSWindow *win = nil;
  osui_on_main(^{
    @autoreleasepool {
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
      [win setReleasedWhenClosed:NO];

      NSView *container = [[NSView alloc] initWithFrame:frame];
      container.autoresizingMask = NSViewWidthSizable | NSViewHeightSizable;
      [win setContentView:container];

      OsuiWindowDelegate *del = [[OsuiWindowDelegate alloc]
          initWithHandle:(jlong)(intptr_t)win];
      [win setDelegate:del];
    }
  });
  return (jlong)(intptr_t)win;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowOpen(JNIEnv *env, jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      [win center];
      [win makeKeyAndOrderFront:nil];
      [NSApp activateIgnoringOtherApps:YES];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowClose(JNIEnv *env, jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      [win close];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [win setTitle:nsTitle];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nWindowTitle(JNIEnv *env, jobject thiz, jlong handle) {
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  __block NSString *t = @"";
  if (win) {
    osui_on_main(^{ t = [win title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowShow(JNIEnv *env, jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      [win orderFront:nil];
    }
  });
}

// ---------------------------------------------------------------------------
// Window close callback registration
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetCloseCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_closeCount; i++) {
    if (g_closes[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_closes[slot].callback) (*env)->DeleteGlobalRef(env, g_closes[slot].callback);
      if (slot != g_closeCount - 1) g_closes[slot] = g_closes[g_closeCount - 1];
      memset(&g_closes[g_closeCount - 1], 0, sizeof(OsuiCloseReg));
      g_closeCount--;
    }
  } else {
    if (slot < 0) {
      if (g_closeCount == g_closeCap) {
        int newCap = g_closeCap ? g_closeCap * 2 : 16;
        OsuiCloseReg *grown = (OsuiCloseReg *)realloc(g_closes,
            (size_t)newCap * sizeof(OsuiCloseReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_closes   = grown;
        g_closeCap = newCap;
      }
      slot = g_closeCount++;
      memset(&g_closes[slot], 0, sizeof(OsuiCloseReg));
    }
    if (g_closes[slot].callback) (*env)->DeleteGlobalRef(env, g_closes[slot].callback);
    g_closes[slot].handle   = handle;
    g_closes[slot].callback = (*env)->NewGlobalRef(env, callback);
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Button
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nButtonCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring title, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsTitle = osui_nsstring(env, title, "Button");
  NSWindow *parentWindow = (NSWindow *)(intptr_t)parent;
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

      osui_attach_view(parentWindow, btn);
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
// ---------------------------------------------------------------------------
// Label (static text)
//
// An NSTextField switched into label mode: not editable, not selectable,
// borderless, no background and no bezel, so it renders as plain static text
// rather than a control.
// ---------------------------------------------------------------------------
// `maxLines`: 1 = a single clipped line, n > 1 = word-wrapped and clipped at
// n lines, 0 = unlimited (word-wrapped onto as many lines as needed).
//
// AppKit clamps `setMaximumNumberOfLines:0` up to 1, so "unlimited" has to be
// expressed with `NSNotFound`, which is what `maximumNumberOfLines` then
// reports back.
static void osui_label_apply_lines(NSTextField *lbl, jint maxLines) {
  if (!lbl) return;
  if (maxLines <= 0) {
    [lbl setMaximumNumberOfLines:NSNotFound];
    [lbl setLineBreakMode:NSLineBreakByWordWrapping];
  } else if (maxLines == 1) {
    [lbl setMaximumNumberOfLines:1];
    [lbl setLineBreakMode:NSLineBreakByClipping];
  } else {
    [lbl setMaximumNumberOfLines:(NSInteger)maxLines];
    [lbl setLineBreakMode:NSLineBreakByWordWrapping];
  }
}

JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nLabelCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h, jint alignment) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  NSWindow *parentWindow = (NSWindow *)(intptr_t)parent;
  __block NSTextField *lbl = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      lbl = [[NSTextField alloc] initWithFrame:frame];
      [lbl setStringValue:nsText];

      // Static-text appearance: never behave like an editable control.
      [lbl setEditable:NO];
      [lbl setSelectable:NO];
      [lbl setBordered:NO];
      [lbl setBezeled:NO];
      [lbl setDrawsBackground:NO];

      [lbl setAlignment:osui_ns_text_alignment(alignment)];
      // Default to a single-line label; callers widen it via setMaxLines.
      osui_label_apply_lines(lbl, 1);

      osui_attach_view(parentWindow, lbl);
    }
  });
  return (jlong)(intptr_t)lbl;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [lbl setStringValue:nsText];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nLabelGetText(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (lbl) {
    osui_on_main(^{ t = [lbl stringValue]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  osui_on_main(^{
    [lbl setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nLabelIsEnabled(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [lbl isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  osui_on_main(^{
    [lbl setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nLabelIsVisible(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [lbl isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  osui_on_main(^{
    [lbl setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (lbl) {
    osui_on_main(^{ frame = [lbl frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetAlignment(JNIEnv *env, jobject thiz,
    jlong handle, jint alignment) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  osui_on_main(^{
    [lbl setAlignment:osui_ns_text_alignment(alignment)];
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nLabelGetAlignment(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  __block NSTextAlignment a = NSTextAlignmentLeft;
  if (lbl) {
    osui_on_main(^{ a = [lbl alignment]; });
  }
  return (jint)osui_jni_text_alignment(a);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetMaxLines(JNIEnv *env, jobject thiz,
    jlong handle, jint maxLines) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  if (!lbl) return;
  osui_on_main(^{
    osui_label_apply_lines(lbl, maxLines);
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nLabelGetMaxLines(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *lbl = (NSTextField *)(intptr_t)handle;
  __block NSInteger n = 1;
  if (lbl) {
    osui_on_main(^{ n = [lbl maximumNumberOfLines]; });
  }
  // AppKit reports NSNotFound for "unlimited"; normalise that to 0.
  if (n == (NSInteger)NSNotFound || n < 0) n = 0;
  return (jint)n;
}
