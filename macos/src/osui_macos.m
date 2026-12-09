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
#import <objc/runtime.h>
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

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiTextReg;

static OsuiTextReg *g_texts = NULL;   // text-change callbacks, per text field
static int g_textCount = 0;
static int g_textCap   = 0;

// Text field handle -> its observer, so programmatic edits can update the
// remembered value and so the observer can be found when a field is removed.
static NSMutableDictionary *g_textTargets = NULL;

// Text area handle -> its observer (which also owns the enclosing scroll
// view), so programmatic edits can update the remembered value and so
// geometry/visibility can be applied to the whole widget.
static NSMutableDictionary *g_areaTargets = NULL;

// List box handle -> its data source/delegate (which also owns the item list
// and the enclosing scroll view), so selection events can be reported and
// geometry/visibility applied to the whole widget.
static NSMutableDictionary *g_listTargets = NULL;

// Slider handle -> its action target (which remembers the last value so the
// next user move can report the value it replaced), so programmatic writes can
// keep that memory in step.
static NSMutableDictionary *g_sliderTargets = NULL;

// Progress bar handle -> its target (which remembers the user's enabled
// intent: the control has no native disabled state of its own).
static NSMutableDictionary *g_progressTargets = NULL;

// Spin box handle -> its action target (which remembers the last value so the
// next user step can report the value it replaced), so programmatic writes can
// keep that memory in step.
static NSMutableDictionary *g_spinTargets = NULL;

// Date picker handle -> its action target (which remembers the last instant so
// the next user pick can report the instant it replaced), so programmatic
// writes can keep that memory in step.
static NSMutableDictionary *g_dateTargets = NULL;

// Colour well handle -> its action target (which remembers the last colour so
// the next user change can report the colour it replaced), so programmatic
// writes can keep that memory in step.
static NSMutableDictionary *g_colorTargets = NULL;

// Font chooser handle -> its target (which owns the font and remembers it so
// the next user change can report the font it replaced), so programmatic writes
// can keep that memory in step.
static NSMutableDictionary *g_fontTargets = NULL;

// File chooser handle -> its target (which owns the picked path), so a pick can
// be reported and the path read back.
static NSMutableDictionary *g_fileTargets = NULL;

// Rating control handle -> its target (which owns the stars and the remembered
// rating), so a rating can be reported, a programmatic write can keep the
// remembered rating in step, and the stars can be redrawn.
static NSMutableDictionary *g_ratingTargets = NULL;

// Panel / group box handle -> its target (which remembers the user's enabled
// intent: the NSBox is an NSView, not an NSControl, so it has no native
// disabled state of its own).
static NSMutableDictionary *g_boxTargets = NULL;

// Stack handle -> its target (which remembers the user's enabled intent and
// the selected card index: the NSStackView is an NSView, not an NSControl, so
// it has no native disabled state, and AppKit exposes no selection accessor).
static NSMutableDictionary *g_stackTargets = NULL;

static OsuiCloseReg *g_closes = NULL;   // close callbacks, per window
static int g_closeCount = 0;
static int g_closeCap   = 0;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiToggleReg;

static OsuiToggleReg *g_toggles = NULL;   // toggle callbacks, per check box
static int g_toggleCount = 0;
static int g_toggleCap   = 0;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiSelectionReg;

static OsuiSelectionReg *g_selections = NULL;   // selection callbacks, per combo box
static int g_selectionCount = 0;
static int g_selectionCap   = 0;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiValueReg;

static OsuiValueReg *g_values = NULL;   // value-change callbacks, per slider
static int g_valueCount = 0;
static int g_valueCap   = 0;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiDateReg;

static OsuiDateReg *g_dates = NULL;   // date-change callbacks, per date picker
static int g_dateCount = 0;
static int g_dateCap   = 0;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiColorReg;

static OsuiColorReg *g_colors = NULL;   // colour-change callbacks, per colour well
static int g_colorCount = 0;
static int g_colorCap   = 0;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiFontReg;

static OsuiFontReg *g_fonts = NULL;   // font-change callbacks, per font chooser
static int g_fontCount = 0;
static int g_fontCap   = 0;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiFileReg;

static OsuiFileReg *g_files = NULL;   // file-chosen callbacks, per file chooser
static int g_fileCount = 0;
static int g_fileCap   = 0;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiRatingReg;

static OsuiRatingReg *g_ratings = NULL;   // rating-change callbacks, per rating control
static int g_ratingCount = 0;
static int g_ratingCap   = 0;

// Combo-box selection resolutions queued on the main queue but not yet
// delivered. AppKit posts the selection-changed notification BEFORE it writes
// the new value into the combo box's `stringValue`, so the delegate cannot
// resolve the index synchronously and defers one turn of the main queue. The
// delegate raises this when it defers and the resolution lowers it when it
// fires; the simulate helper drains on it so callers observe the event
// synchronously. Only the main queue ever writes it.
static volatile int g_pending_selections = 0;

static volatile int g_loopRunning = 0;   // 1 while the event pump is live
static volatile int g_loopEntered = 0;   // 1 once the pump has started

/* Every window ever created, so the event pump can keep the app alive while a
 * window is up, and so window state can be inspected between calls. */
static NSMutableArray *g_windows = NULL;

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

// Pump the main run loop until `cond` holds, or `timeout` seconds elapse.
//
// Animated AppKit state changes (miniaturise, deminiaturise) settle
// asynchronously: the state flag only flips once the animation has been
// serviced by the run loop. A caller that issued such a change and then asks
// `is...` on the same thread would otherwise observe the pre-change state, so
// the change functions drain the event queue here until the effect is visible
// (bounded, so a state the OS refuses to apply cannot wedge the caller).
static void osui_pump_until(BOOL (^cond)(void), NSTimeInterval timeout) {
  if (NSApp == nil) return;
  NSDate *deadline = [NSDate dateWithTimeIntervalSinceNow:timeout];
  while (!cond()) {
    NSTimeInterval left = [deadline timeIntervalSinceNow];
    if (left <= 0) return;
    NSTimeInterval slice = (left < 0.02) ? left : 0.02;
    NSEvent *evt = [NSApp nextEventMatchingMask:NSEventMaskAny
                                      untilDate:[NSDate dateWithTimeIntervalSinceNow:slice]
                                         inMode:NSDefaultRunLoopMode
                                       dequeue:YES];
    if (evt != nil) {
      [NSApp sendEvent:evt];
    }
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

// Remember a window so it can be inspected between calls.
static void osui_track_window(NSWindow *win) {
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      if (g_windows == NULL) {
        g_windows = [[NSMutableArray alloc] initWithCapacity:8];
      }
      if ([g_windows indexOfObject:win] == NSNotFound) {
        [g_windows addObject:win];
      }
    }
  });
}

// How many tracked windows are currently on screen.
static int osui_visible_window_count(void) {
  __block int count = 0;
  osui_on_main(^{
    @autoreleasepool {
      for (NSWindow *w in g_windows) {
        if ([w isVisible]) count++;
      }
    }
  });
  return count;
}

// ---------------------------------------------------------------------------
// View helpers shared by every widget
// ---------------------------------------------------------------------------
// The view a container parents its children into: a window's content view, or
// the container view itself when the parent is a panel / group box (an NSView
// subclass). Returns nil for a parent that is neither.
static NSView *osui_container_view(id parent) {
  if ([parent isKindOfClass:[NSWindow class]]) {
    return [(NSWindow *)parent contentView];
  }
  if ([parent isKindOfClass:[NSView class]]) {
    return (NSView *)parent;
  }
  return nil;
}

// Attach `view` to the parent container. A window parent gets the existing
// content-view behaviour (attach to the content view, or make `view` the
// content view when the window has none yet) so several widgets can coexist in
// one window; a panel / group box parent simply adopts `view` as a subview.
static void osui_attach_view(id parent, NSView *view) {
  if (!parent || !view) return;
  if ([parent isKindOfClass:[NSWindow class]]) {
    NSWindow *win = (NSWindow *)parent;
    NSView *content = [win contentView];
    if (content && ![content isKindOfClass:[NSControl class]]) {
      [content addSubview:view];
    } else {
      [win setContentView:view];
    }
  } else if ([parent isKindOfClass:[NSView class]]) {
    [(NSView *)parent addSubview:view];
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

  jobject cb  = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_cbCount; i++) {
    if (g_cbs[i].handle == handle) {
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

  // The methodID is taken from the callback's INTERFACE, not from its runtime
  // class: the interface methodID is valid for every implementation and
  // dispatches virtually, so this one cached methodID serves every widget that
  // reports an action. Taking it from one widget's callback class and caching
  // it here would be invalid — and crash — for a different widget's callback
  // (e.g. a search field's after a button's has populated the cache), which is
  // the trap this avoids. Every other fire function looks its methodID up the
  // same way.
  static jmethodID actionMethod = NULL;   // ActionCallback.onClick(J)V
  if (actionMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/ActionCallback");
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

// AppKit window subclass.
//
// `NSWindow.canBecomeKeyWindow` is not part of the public AppKit header, so
// the focusable flag is modelled by overriding the delegate-facing hook and
// exposing it as a property we control. Subclassing is the supported way to
// change when a window accepts focus: NSWindow asks `canBecomeKeyWindow` on
// the window itself, and for a titled window the default is YES only when it
// is a normal window.
@interface OsuiWindow : NSWindow

/// Set from Scala via `nWindowSetFocusable`.
@property (nonatomic, assign) BOOL focusable;
@end

@implementation OsuiWindow

- (instancetype)initWithContentRect:(NSRect)contentRect
                          styleMask:(NSWindowStyleMask)styleMask
                            backing:(NSBackingStoreType)backingType
                              defer:(BOOL)deferFlag {
  if (self = [super initWithContentRect:contentRect
                              styleMask:styleMask
                                backing:backingType
                                  defer:deferFlag]) {
    _focusable = YES;
  }
  return self;
}

// AppKit consults this before making a window key.
- (BOOL)canBecomeKeyWindow {
  return self.focusable;
}

// A window that cannot become key must also not accept the mouse.
- (BOOL)canBecomeMainWindow {
  return self.focusable;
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
      // An OsuiWindow (rather than a bare NSWindow) so the focusable flag in
      // nWindowSetFocusable can be honoured.
      win = [[OsuiWindow alloc] initWithContentRect:frame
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

      osui_track_window(win);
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
// Window geometry, visibility, minimisation and activation
// ---------------------------------------------------------------------------
// A window's geometry is reported as the *content* area, not the whole frame.
// A titled window's frame includes the title bar, so reporting the frame would
// make `bounds` disagree with the coordinates the child widgets are laid out
// in (children live in the content view). Reporting the content rect keeps
// `bounds` and the children's frames in one coordinate system, and makes
// `Rectangle(x, y, w, h)` round-trip exactly.
// AppKit's origin is the bottom-left corner and `y` grows upwards.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      // Scala deals in the content area, so the content rect is expanded to the
      // whole frame before being handed to AppKit.
      NSRect content = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      [win setFrame:[win frameRectForContentRect:content] display:YES];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect content = NSZeroRect;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (win) {
    osui_on_main(^{ content = [win contentRectForFrameRect:[win frame]]; });
  }

  jint buf[4];
  buf[0] = (jint)content.origin.x;
  buf[1] = (jint)content.origin.y;
  buf[2] = (jint)content.size.width;
  buf[3] = (jint)content.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}


// Hide the window without destroying it, so it can be shown again later.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowHide(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      [win orderOut:nil];
    }
  });
}

// Whether the window is currently on screen.
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWindowIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return JNI_FALSE;
  __block BOOL visible = NO;
  osui_on_main(^{ visible = [win isVisible]; });
  return visible ? JNI_TRUE : JNI_FALSE;
}

// Minimise ("miniaturise") the window into the Dock.
//
// Miniaturise is animated, so the run loop is drained until the state flag
// flips (bounded) — a following `isMiniaturized` query observes the effect.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowMinimize(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      [win miniaturize:nil];
      osui_pump_until(^BOOL{ return [win isMiniaturized]; }, 2.0);
    }
  });
}

// Restore a minimised window.
//
// Like miniaturise this is animated; the run loop is drained until the state
// flag flips (bounded).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowDeminiaturize(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      [win deminiaturize:nil];
      osui_pump_until(^BOOL{ return ![win isMiniaturized]; }, 2.0);
    }
  });
}

// Whether the window is currently sitting in the Dock.
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWindowIsMinimized(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return JNI_FALSE;
  __block BOOL min = NO;
  osui_on_main(^{ min = [win isMiniaturized]; });
  return min ? JNI_TRUE : JNI_FALSE;
}

// Zoom = the user-facing "maximise". AppKit's `zoom:` toggles: a zoomed window
// returns to the frame it had before, which is exactly the behaviour a
// maximise/restore button needs.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowMaximize(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      [win zoom:nil];
    }
  });
}

// Whether the window is currently zoomed (maximised).
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWindowIsMaximized(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return JNI_FALSE;
  __block BOOL max = NO;
  osui_on_main(^{ max = [win isZoomed]; });
  return max ? JNI_TRUE : JNI_FALSE;
}

// Raise the window above every other window on the screen.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowRaise(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      [win orderFrontRegardless];
    }
  });
}

// Lower the window below every other window on the screen.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowLower(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      [win orderBack:nil];
    }
  });
}

// Activation and focus
//
// Activation is a *request* to the OS, not a guarantee: recent macOS versions
// refuse to let a process launched in the background take focus, so a caller
// must treat `isActive` afterwards as advisory rather than as the outcome of
// this call. The window is still ordered front and made key as far as the OS
// allows.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowActivate(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;

  if ([NSThread isMainThread]) {
    [NSApp activateIgnoringOtherApps:YES];
    [win makeKeyAndOrderFront:nil];
    return;
  }

  dispatch_sync(dispatch_get_main_queue(), ^{
    @autoreleasepool {
      [NSApp activateIgnoringOtherApps:YES];
      [win makeKeyAndOrderFront:nil];
    }
  });
}

// Whether this window is the application's key (focused) window.
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWindowIsActive(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return JNI_FALSE;
  __block BOOL active = NO;
  osui_on_main(^{ active = [win isKeyWindow]; });
  return active ? JNI_TRUE : JNI_FALSE;
}

// Whether the window may become key at all.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetFocusable(JNIEnv *env,
    jobject thiz, jlong handle, jboolean focusable) {
  (void)env;
  (void)thiz;
  OsuiWindow *win = (OsuiWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      // AppKit consults `canBecomeKeyWindow` before a window is made key, so
      // setting the flag is enough; the window keeps any focus it already has
      // until the user or application moves focus elsewhere.
      win.focusable = (focusable ? YES : NO);
    }
  });
}

// Whether the window may take keyboard focus.
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWindowIsFocusable(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  OsuiWindow *win = (OsuiWindow *)(intptr_t)handle;
  if (!win) return JNI_FALSE;
  __block BOOL focusable = NO;
  osui_on_main(^{ focusable = win.focusable; });
  return focusable ? JNI_TRUE : JNI_FALSE;
}

// Give keyboard focus to a specific view inside the window, so the window's
// contents become first responder. A zero `view` releases first responder.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetFirstResponder(JNIEnv *env,
    jobject thiz, jlong handle, jlong view) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  NSView *target = (NSView *)(intptr_t)view;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      if (target) {
        [win makeFirstResponder:target];
      } else {
        [win makeFirstResponder:nil];
      }
    }
  });
}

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
  id parentView = (id)(intptr_t)parent;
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

      osui_attach_view(parentView, lbl);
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

// ---------------------------------------------------------------------------
// Text field (single-line editable input)
//
// An editable NSTextField. Text-change events arrive by observing
// NSControlTextDidChangeNotification for this specific control - which is what
// AppKit posts while the user types - so the Scala callback can be given both
// the old and the new value.
// ---------------------------------------------------------------------------

static void osui_fire_text_change(jlong handle, NSString *oldValue, NSString *newValue);

// Notification observer for one text field.
//
// `lastValue` remembers what the field held when the last change was reported:
// AppKit only tells us the new text, so the previous value has to be kept here
// in order to fill both fields of ValueChangeEvent.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiButtonTarget and
// OsuiWindowDelegate). It therefore outlives the field it observes.
@interface OsuiTextTarget : NSObject
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h value:(NSString *)v;
-(void)controlTextDidChange:(NSNotification *)note;

// Keeps the remembered value in step with the control after a programmatic
// write, which must NOT be reported as a user edit.
@property(nonatomic, copy) NSString *lastValue;
@end

@implementation OsuiTextTarget

-(instancetype)initWithHandle:(jlong)h value:(NSString *)v {
  if (self = [super init]) {
    self->handle = h;
    self.lastValue = v;   // `copy` property: retained for the field's lifetime
  }
  return self;
}

// AppKit calls this while the user types into the observed field.
-(void)controlTextDidChange:(NSNotification *)note {
  NSTextField *field = (NSTextField *)note.object;
  if (!field) return;
  @autoreleasepool {
    NSString *current = [field stringValue];
    // The `lastValue` setter below releases the value it replaces, so `previous`
    // must not be a bare pointer to the ivar: keep a reference that survives for
    // the duration of the fire. Otherwise `previous` dangles and
    // osui_fire_text_change would message freed memory (a use-after-free).
    NSString *previous = self.lastValue ? [[self.lastValue copy] autorelease] : @"";
    self.lastValue = current;
    osui_fire_text_change(self->handle, previous, current);
  }
}

@end

// Dispatch a text change to the Scala callback registered for `handle`.
static void osui_fire_text_change(jlong handle, NSString *oldValue, NSString *newValue) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_textCount; i++) {
    if (g_texts[i].handle == handle) { cb = g_texts[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID textChangeMethod = NULL;
  if (textChangeMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/TextChangeCallback");
    if (decl) {
      textChangeMethod = (*je)->GetMethodID(je, decl, "onTextChanged",
          "(Ljava/lang/String;Ljava/lang/String;)V");
    }
  }

  if (textChangeMethod != NULL) {
    jstring jOld = (*je)->NewStringUTF(je, [oldValue UTF8String]);
    jstring jNew = (*je)->NewStringUTF(je, [newValue UTF8String]);
    (*je)->CallVoidMethod(je, cb, textChangeMethod, jOld, jNew);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
    if (jOld) (*je)->DeleteLocalRef(je, jOld);
    if (jNew) (*je)->DeleteLocalRef(je, jNew);
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Text field JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTextFieldCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  id parentView = (id)(intptr_t)parent;
  __block NSTextField *field = nil;
  __block OsuiTextTarget *target = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      field = [[NSTextField alloc] initWithFrame:frame];
      [field setStringValue:nsText];

      // Editable single-line input: this is what distinguishes a text field
      // from a label, so it gets a border and a background.
      [field setEditable:YES];
      [field setSelectable:YES];
      [field setBordered:YES];
      [field setBezeled:YES];
      [field setBezelStyle:NSTextFieldRoundedBezel];
      [field setDrawsBackground:YES];
      [field setMaximumNumberOfLines:1];
      [field setLineBreakMode:NSLineBreakByClipping];

      // Observe typing in this control so Scala sees the text change. The
      // observer is created here and intentionally kept (see OsuiTextTarget).
      target = [[OsuiTextTarget alloc]
          initWithHandle:(jlong)(intptr_t)field value:nsText];
      [[NSNotificationCenter defaultCenter]
          addObserver:target
             selector:@selector(controlTextDidChange:)
                 name:NSControlTextDidChangeNotification
               object:field];
      if (!g_textTargets) g_textTargets = [[NSMutableDictionary alloc] init];
      g_textTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)field]] = target;

      osui_attach_view(parentView, field);
    }
  });
  return (jlong)(intptr_t)field;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [field setStringValue:nsText];
    // A programmatic write is not a user edit, but the remembered value still
    // has to follow the control or the next edit would report a stale "old".
    OsuiTextTarget *t = g_textTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)field]];
    if ([t isKindOfClass:[OsuiTextTarget class]]) {
      [(OsuiTextTarget *)t setLastValue:nsText];
    }
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nTextFieldGetText(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (field) {
    osui_on_main(^{ t = [field stringValue]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextFieldIsEnabled(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [field isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextFieldIsVisible(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [field isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (field) {
    osui_on_main(^{ frame = [field frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetPlaceholder(JNIEnv *env, jobject thiz,
    jlong handle, jstring placeholder) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  NSString *nsText = osui_nsstring(env, placeholder, "");
  osui_on_main(^{
    [field setPlaceholderString:nsText];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nTextFieldGetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (field) {
    osui_on_main(^{ t = [field placeholderString]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetEditable(JNIEnv *env, jobject thiz,
    jlong handle, jboolean editable) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setEditable:(BOOL)editable];
    [field setSelectable:(BOOL)editable];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextFieldIsEditable(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextField *field = (NSTextField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL e = NO;
  osui_on_main(^{ e = [field isEditable]; });
  return (jboolean)e;
}

// ---------------------------------------------------------------------------
// Text field: Scala text-change callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetTextChangeCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_textCount; i++) {
    if (g_texts[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
      if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
      if (slot != g_textCount - 1) g_texts[slot] = g_texts[g_textCount - 1];
      memset(&g_texts[g_textCount - 1], 0, sizeof(OsuiTextReg));
      g_textCount--;
    }
  } else {
    if (slot < 0) {
      if (g_textCount == g_textCap) {
        int newCap = g_textCap ? g_textCap * 2 : 16;
        OsuiTextReg *grown = (OsuiTextReg *)realloc(g_texts,
            (size_t)newCap * sizeof(OsuiTextReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_texts   = grown;
        g_textCap = newCap;
      }
      slot = g_textCount++;
      memset(&g_texts[slot], 0, sizeof(OsuiTextReg));
    }
    if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
    if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
    g_texts[slot].handle   = handle;
    g_texts[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_texts[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: replace the field's contents and report it as a user edit.
//
// Typing into a field requires a live event loop and a keyboard focus, which
// the synchronous JNI tests do not have. This drives the same Scala callback
// the real typing path reaches, with the same old/new values, so the
// registration and dispatch logic is genuinely exercised.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextFieldEdit(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  NSView *view = (NSView *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      NSTextField *field = (NSTextField *)view;
      if (!field) return;
      OsuiTextTarget *target = g_textTargets[[NSNumber numberWithLongLong:handle]];
      // The `lastValue` setter below releases the value it replaces, so
      // `previous` must not be a bare pointer to the ivar: keep a reference
      // that survives for the duration of the fire (the same rule the typing
      // observers follow), or `previous` dangles and
      // osui_fire_text_change would message freed memory.
      NSString *previous = (target && target.lastValue)
          ? [[target.lastValue copy] autorelease] : @"";
      [field setStringValue:nsText];
      if (target) target.lastValue = nsText;
      osui_fire_text_change((jlong)(intptr_t)field, previous, nsText);
    }
  });
}

// ---------------------------------------------------------------------------
// Password field (single-line secret input)
//
// An NSSecureTextField — an NSTextField whose cell renders every character as
// a bullet. It is still an ordinary NSControl, so the text field machinery
// applies unchanged: the same NSControlTextDidChangeNotification observation
// and the same OsuiTextTarget, and `stringValue` still returns the real text
// (masking is a rendering concern, not a transformation of the value).
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiButtonTarget and
// OsuiTextTarget), so it outlives the field it observes.
// ---------------------------------------------------------------------------

JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nPasswordFieldCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  id parentView = (id)(intptr_t)parent;
  __block NSSecureTextField *field = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      field = [[NSSecureTextField alloc] initWithFrame:frame];
      [field setStringValue:nsText];

      // The same editable single-line appearance as a text field; the only
      // difference is the cell, which masks every character on screen.
      [field setEditable:YES];
      [field setSelectable:YES];
      [field setBordered:YES];
      [field setBezeled:YES];
      [field setBezelStyle:NSTextFieldRoundedBezel];
      [field setDrawsBackground:YES];
      [field setMaximumNumberOfLines:1];
      [field setLineBreakMode:NSLineBreakByClipping];

      // Observe typing in this control so Scala sees the text change. The
      // observer is created here and intentionally kept (see OsuiTextTarget).
      OsuiTextTarget *target = [[OsuiTextTarget alloc]
          initWithHandle:(jlong)(intptr_t)field value:nsText];
      [[NSNotificationCenter defaultCenter]
          addObserver:target
             selector:@selector(controlTextDidChange:)
                 name:NSControlTextDidChangeNotification
               object:field];
      if (!g_textTargets) g_textTargets = [[NSMutableDictionary alloc] init];
      g_textTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)field]] = target;

      osui_attach_view(parentView, field);
    }
  });
  return (jlong)(intptr_t)field;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  if (!field) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [field setStringValue:nsText];
    // A programmatic write is not a user edit, but the remembered value still
    // has to follow the control or the next edit would report a stale "old".
    OsuiTextTarget *t = g_textTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)field]];
    if ([t isKindOfClass:[OsuiTextTarget class]]) {
      [(OsuiTextTarget *)t setLastValue:nsText];
    }
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nPasswordFieldGetText(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (field) {
    osui_on_main(^{ t = [field stringValue]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nPasswordFieldIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [field isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nPasswordFieldIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [field isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  if (field) {
    osui_on_main(^{ frame = [field frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle, jstring placeholder) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  if (!field) return;
  NSString *nsText = osui_nsstring(env, placeholder, "");
  osui_on_main(^{
    [field setPlaceholderString:nsText];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nPasswordFieldGetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (field) {
    osui_on_main(^{ t = [field placeholderString]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetEditable(JNIEnv *env,
    jobject thiz, jlong handle, jboolean editable) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setEditable:(BOOL)editable];
    [field setSelectable:(BOOL)editable];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nPasswordFieldIsEditable(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSecureTextField *field = (NSSecureTextField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL e = NO;
  osui_on_main(^{ e = [field isEditable]; });
  return (jboolean)e;
}

// ---------------------------------------------------------------------------
// Password field: Scala text-change callback registration
// ---------------------------------------------------------------------------
// Shares the text field's registration table and TextChangeCallback
// contract: a secure field reports the same ValueChangeEvent, so both route
// through the same dispatch. At most one registration per native handle; a
// NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetTextChangeCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_textCount; i++) {
    if (g_texts[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
      if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
      if (slot != g_textCount - 1) g_texts[slot] = g_texts[g_textCount - 1];
      memset(&g_texts[g_textCount - 1], 0, sizeof(OsuiTextReg));
      g_textCount--;
    }
  } else {
    if (slot < 0) {
      if (g_textCount == g_textCap) {
        int newCap = g_textCap ? g_textCap * 2 : 16;
        OsuiTextReg *grown = (OsuiTextReg *)realloc(g_texts,
            (size_t)newCap * sizeof(OsuiTextReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_texts   = grown;
        g_textCap = newCap;
      }
      slot = g_textCount++;
      memset(&g_texts[slot], 0, sizeof(OsuiTextReg));
    }
    if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
    if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
    g_texts[slot].handle   = handle;
    g_texts[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_texts[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: replace the secure field's contents and report it as a user
// edit.
//
// Typing into a field requires a live event loop and a keyboard focus, which
// the synchronous JNI tests do not have. This drives the same Scala callback
// the real typing path reaches, with the same old/new values, so the
// registration and dispatch logic is genuinely exercised.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulatePasswordFieldEdit(JNIEnv *env,
    jobject thiz, jlong handle, jstring text) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  NSView *view = (NSView *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      NSTextField *field = (NSTextField *)view;
      if (!field) return;
      OsuiTextTarget *target = g_textTargets[[NSNumber numberWithLongLong:handle]];
      // The `lastValue` setter below releases the value it replaces, so
      // `previous` must not be a bare pointer to the ivar: keep a reference
      // that survives for the duration of the fire (the same rule the typing
      // observers follow), or `previous` dangles and
      // osui_fire_text_change would message freed memory.
      NSString *previous = (target && target.lastValue)
          ? [[target.lastValue copy] autorelease] : @"";
      [field setStringValue:nsText];
      if (target) target.lastValue = nsText;
      osui_fire_text_change((jlong)(intptr_t)field, previous, nsText);
    }
  });
}

// ---------------------------------------------------------------------------
// Text area (multi-line editable input)
//
// An NSTextView embedded in an NSScrollView — the standard AppKit arrangement
// for a scrollable multi-line editor. The native handle is the text view
// itself (the object that holds the text); the enclosing scroll view is the
// widget the user actually sees, so geometry and visibility are applied to
// it. The observer below keeps both.
//
// Text-change events arrive through the NSTextViewDelegate `textDidChange:`
// hook, which AppKit fires while the user types or pastes. A programmatic
// `setString:` does NOT fire it (verified against the SDK headers and a
// standalone probe), so programmatic writes stay silent — the same contract
// the text field keeps.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiTextTarget and
// OsuiCheckTarget), so it outlives the area it observes.
// ---------------------------------------------------------------------------

@interface OsuiTextAreaTarget : NSObject <NSTextViewDelegate>
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h value:(NSString *)v;

// The scroll view the text view is embedded in. Geometry and visibility are
// applied to it; retained for the area's lifetime.
@property(nonatomic, retain) NSScrollView *scrollView;

// User intent for the two independent switches. NSTextView has no enabled
// switch of its own, so the applied editable/selectable state is
// `userEnabled && userEditable`.
@property(nonatomic) BOOL userEnabled;
@property(nonatomic) BOOL userEditable;

// Keeps the remembered value in step with the control after a programmatic
// write, which must NOT be reported as a user edit.
@property(nonatomic, copy) NSString *lastValue;
@end

@implementation OsuiTextAreaTarget

-(instancetype)initWithHandle:(jlong)h value:(NSString *)v {
  if (self = [super init]) {
    self->handle = h;
    self.userEnabled = YES;
    self.userEditable = YES;
    self.lastValue = v;   // `copy` property: retained for the area's lifetime
  }
  return self;
}

// AppKit calls this while the user types or pastes into the observed area.
-(void)textDidChange:(NSNotification *)note {
  NSTextView *view = (NSTextView *)note.object;
  if (!view) return;
  @autoreleasepool {
    NSString *current = [view string] ?: @"";
    // The `lastValue` setter below releases the value it replaces, so `previous`
    // must not be a bare pointer to the ivar: keep a reference that survives for
    // the duration of the fire. Otherwise `previous` dangles and
    // osui_fire_text_change would message freed memory — the crash seen when the
    // user first types into the area.
    NSString *previous = self.lastValue ? [[self.lastValue copy] autorelease] : @"";
    self.lastValue = current;
    osui_fire_text_change(self->handle, previous, current);
  }
}

@end

// The observer for the text area with the given handle, or NULL. Must be
// called on the main thread (the dictionary is main-thread only), which is
// always the case inside an osui_on_main block.
static OsuiTextAreaTarget *osui_area_target(jlong handle) {
  if (!g_areaTargets) return NULL;
  OsuiTextAreaTarget *t = g_areaTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiTextAreaTarget class]] ? t : NULL;
}

// Re-applies the two intent flags to the control: an area is editable and
// selectable only while both switches are on.
static void osui_area_apply_flags(NSTextView *view, OsuiTextAreaTarget *t) {
  if (!view || !t) return;
  BOOL on = (t.userEnabled && t.userEditable) ? YES : NO;
  [view setEditable:on];
  [view setSelectable:on];
}

// ---------------------------------------------------------------------------
// Text area JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTextAreaCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  id parentView = (id)(intptr_t)parent;
  __block NSTextView *view = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      view = [[NSTextView alloc] initWithFrame:frame];
      [view setString:nsText];
      [view setEditable:YES];
      [view setSelectable:YES];
      // Grow downward with the content so the scroller can appear, and wrap
      // lines to the visible width — the behaviour a text area is expected
      // to have on every OS.
      [view setVerticallyResizable:YES];
      [view setHorizontallyResizable:NO];
      NSTextContainer *container = [view textContainer];
      if (container) [container setWidthTracksTextView:YES];

      OsuiTextAreaTarget *target = [[OsuiTextAreaTarget alloc]
          initWithHandle:(jlong)(intptr_t)view value:nsText];

      // The scroll view is the widget the user sees: a bezel border plus a
      // vertical scroller that becomes useful once the text outgrows the
      // frame. Geometry and visibility are applied to it.
      NSScrollView *scroll = [[NSScrollView alloc] initWithFrame:frame];
      [scroll setDocumentView:view];
      [scroll setHasVerticalScroller:YES];
      [scroll setHasHorizontalScroller:NO];
      [scroll setBorderType:NSBezelBorder];
      target.scrollView = scroll;
      [view setDelegate:target];

      if (!g_areaTargets) g_areaTargets = [[NSMutableDictionary alloc] init];
      g_areaTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)view]] = target;

      osui_attach_view(parentView, scroll);
    }
  });
  return (jlong)(intptr_t)view;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [view setString:nsText];
    // A programmatic write is not a user edit, but the remembered value still
    // has to follow the control or the next edit would report a stale "old".
    OsuiTextAreaTarget *t = osui_area_target(handle);
    if (t) t.lastValue = nsText;
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nTextAreaGetText(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  __block NSString *t = @"";
  if (view) {
    osui_on_main(^{ t = [view string]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

// An NSTextView has no enabled switch of its own, so `enabled` is the user
// intent remembered on the observer; the applied editable/selectable state
// follows it (see osui_area_apply_flags).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    OsuiTextAreaTarget *t = osui_area_target(handle);
    if (!t) return;
    t.userEnabled = (enabled ? YES : NO);
    osui_area_apply_flags(view, t);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextAreaIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiTextAreaTarget *t = osui_area_target(handle);
    e = t ? t.userEnabled : YES;
  });
  return (jboolean)e;
}

// Visibility is applied to the scroll view: it is the widget on screen, so
// hiding it hides the bezel and the text together.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  if (!handle) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTextAreaTarget *t = osui_area_target(handle);
      if (t && t.scrollView) {
        [t.scrollView setHidden:!(BOOL)visible];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextAreaIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  __block BOOL hidden = YES;
  osui_on_main(^{
    OsuiTextAreaTarget *t = osui_area_target(handle);
    hidden = (t && t.scrollView) ? [t.scrollView isHidden] : YES;
  });
  return (jboolean)!hidden;
}

// Geometry is applied to the scroll view; the text view inside it resizes
// with the clip view.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  osui_on_main(^{
    @autoreleasepool {
      OsuiTextAreaTarget *t = osui_area_target(handle);
      if (t && t.scrollView) {
        [t.scrollView setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
      }
    }
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  osui_on_main(^{
    OsuiTextAreaTarget *t = osui_area_target(handle);
    if (t && t.scrollView) frame = [t.scrollView frame];
  });

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetEditable(JNIEnv *env, jobject thiz,
    jlong handle, jboolean editable) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    OsuiTextAreaTarget *t = osui_area_target(handle);
    if (!t) return;
    t.userEditable = (editable ? YES : NO);
    osui_area_apply_flags(view, t);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextAreaIsEditable(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return JNI_FALSE;
  __block BOOL e = NO;
  osui_on_main(^{ e = [view isEditable]; });
  return (jboolean)e;
}

// ---------------------------------------------------------------------------
// Text area: Scala text-change callback registration
// ---------------------------------------------------------------------------
// Shares the text field's registration table and TextChangeCallback
// contract: an area reports the same ValueChangeEvent, so both route through
// the same dispatch. At most one registration per native handle; a NULL
// callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetTextChangeCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_textCount; i++) {
    if (g_texts[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
      if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
      if (slot != g_textCount - 1) g_texts[slot] = g_texts[g_textCount - 1];
      memset(&g_texts[g_textCount - 1], 0, sizeof(OsuiTextReg));
      g_textCount--;
    }
  } else {
    if (slot < 0) {
      if (g_textCount == g_textCap) {
        int newCap = g_textCap ? g_textCap * 2 : 16;
        OsuiTextReg *grown = (OsuiTextReg *)realloc(g_texts,
            (size_t)newCap * sizeof(OsuiTextReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_texts   = grown;
        g_textCap = newCap;
      }
      slot = g_textCount++;
      memset(&g_texts[slot], 0, sizeof(OsuiTextReg));
    }
    if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
    if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
    g_texts[slot].handle   = handle;
    g_texts[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_texts[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: replace the area's contents and report it as a user edit.
//
// Typing into an area requires a live event loop and a keyboard focus, which
// the synchronous JNI tests do not have. This drives the same Scala callback
// the real typing path reaches, with the same old/new values, so the
// registration and dispatch logic is genuinely exercised.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextAreaEdit(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  NSView *view = (NSView *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      NSTextView *area = (NSTextView *)view;
      if (!area) return;
      OsuiTextAreaTarget *target = osui_area_target(handle);
      // The `lastValue` setter below releases the value it replaces, so
      // `previous` must not be a bare pointer to the ivar: keep a reference
      // that survives for the duration of the fire (the same rule the typing
      // observers follow), or `previous` dangles and
      // osui_fire_text_change would message freed memory.
      NSString *previous = (target && target.lastValue)
          ? [[target.lastValue copy] autorelease] : @"";
      [area setString:nsText];
      if (target) target.lastValue = nsText;
      osui_fire_text_change(handle, previous, nsText);
    }
  });
}

// ---------------------------------------------------------------------------
// Test helper: insert text through AppKit's real editing entry point.
//
// nSimulateTextAreaEdit replaces the contents and fires the Scala callback
// directly, which BYPASSES the NSTextViewDelegate hook. This instead calls
// insertText: — the same entry point the keyboard uses — so the real
// textDidChange: path (and the old/new value handling around it) is genuinely
// exercised by the test suite for the first time.
//
// Note: the use-after-free this was added around is not reliably reproducible
// from a test — a freed block that happens not to be reused reads back the
// stale value — so this guards the real path's behaviour, not the UAF itself.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextAreaType(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  NSView *view = (NSView *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      NSTextView *area = (NSTextView *)view;
      if (!area) return;
      // Append at the end, exactly as typing would.
      NSRange end = NSMakeRange([[area string] length], 0);
      [area insertText:nsText replacementRange:end];
    }
  });
}

// ---------------------------------------------------------------------------
// Check box state mapping
// ---------------------------------------------------------------------------

// osui.common.CheckState jniValue -> NSControlStateValue
static NSInteger osui_ns_check_state(jint state) {
  switch (state) {
    case 1: return NSControlStateValueOn;
    case 2: return NSControlStateValueMixed;
    default: return NSControlStateValueOff;
  }
}

// NSControlStateValue -> osui.common.CheckState jniValue
static jint osui_jni_check_state(NSInteger state) {
  switch (state) {
    case NSControlStateValueOn: return 1;
    case NSControlStateValueMixed: return 2;
    default: return 0;
  }
}

// ---------------------------------------------------------------------------
// Check box
//
// An NSButton in switch mode, which renders as a check box and reports
// NSControlStateValueOn / Off / Mixed.
//
// AppKit reports only the *new* state when the user toggles, so the previous
// one is remembered on the target - the same approach the text field uses for
// its old value.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiButtonTarget and
// OsuiTextTarget), so it outlives the control it observes.
// ---------------------------------------------------------------------------

static void osui_fire_toggle(jlong handle, jint oldState, jint newState);

@interface OsuiCheckTarget : NSObject
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h state:(NSInteger)s;
-(void)fire:(id)sender;

// The state the control held before the last reported change. Kept as a
// property so a programmatic write can update it without firing an event.
@property(nonatomic) NSInteger lastState;
@end

@implementation OsuiCheckTarget

-(instancetype)initWithHandle:(jlong)h state:(NSInteger)s {
  if (self = [super init]) {
    self->handle = h;
    self.lastState = s;
  }
  return self;
}

// AppKit calls this when the user toggles the box.
-(void)fire:(id)sender {
  (void)sender;
  NSButton *box = (NSButton *)(intptr_t)self->handle;
  if (!box) return;
  NSInteger current = [box state];
  NSInteger previous = self.lastState;
  self.lastState = current;
  osui_fire_toggle(
      self->handle,
      osui_jni_check_state(previous),
      osui_jni_check_state(current));
}

@end

// Dispatch a toggle to the Scala callback registered for `handle`.
static void osui_fire_toggle(jlong handle, jint oldState, jint newState) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_toggleCount; i++) {
    if (g_toggles[i].handle == handle) { cb = g_toggles[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID toggleMethod = NULL;
  if (toggleMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/ToggleCallback");
    if (decl) {
      toggleMethod = (*je)->GetMethodID(je, decl, "onStateChanged", "(II)V");
    }
  }

  if (toggleMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, toggleMethod, (jint)oldState, (jint)newState);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Check box JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nCheckBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring title, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsTitle = osui_nsstring(env, title, "Check box");
  id parentView = (id)(intptr_t)parent;
  __block NSButton *box = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      box = [[NSButton alloc] initWithFrame:frame];
      [box setTitle:nsTitle];
      // Switch mode is what makes an NSButton render as a check box.
      [box setButtonType:NSButtonTypeSwitch];
      [box setBezelStyle:NSBezelStyleSmallSquare];
      [box setAllowsMixedState:YES];
      [box setState:NSControlStateValueOff];

      OsuiCheckTarget *target = [[OsuiCheckTarget alloc]
          initWithHandle:(jlong)(intptr_t)box state:NSControlStateValueOff];
      [box setTarget:target];
      [box setAction:@selector(fire:)];

      osui_attach_view(parentView, box);
    }
  });
  return (jlong)(intptr_t)box;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [box setTitle:nsTitle];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nCheckBoxGetTitle(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  __block NSString *t = @"";
  if (box) {
    osui_on_main(^{ t = [box title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetState(JNIEnv *env, jobject thiz,
    jlong handle, jint state) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setState:osui_ns_check_state(state)];
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nCheckBoxGetState(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  __block NSInteger st = NSControlStateValueOff;
  if (box) {
    osui_on_main(^{ st = [box state]; });
  }
  return (jint)osui_jni_check_state(st);
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCheckBoxSupportsMixedState(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return JNI_FALSE;
  __block BOOL mixed = NO;
  osui_on_main(^{ mixed = [box allowsMixedState]; });
  return (jboolean)mixed;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCheckBoxIsEnabled(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [box isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCheckBoxIsVisible(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [box isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;
  osui_on_main(^{
    [box setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSButton *box = (NSButton *)(intptr_t)handle;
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
// Check box: Scala toggle callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetStateChangedCallback(JNIEnv *env,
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
// Test helper: toggle a check box as if the user clicked it.
//
// A real click needs an event loop and keyboard/mouse focus, which the
// synchronous JNI tests do not have. This flips the state and routes it
// through the same Scala callback the real toggle reaches, so the
// registration and dispatch logic is genuinely exercised.
//
// The check box's action target keeps its own `lastState`, so it is looked up
// and updated here too - otherwise the next real click would report a stale
// "previous" state.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateToggle(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  NSButton *box = (NSButton *)(intptr_t)handle;
  if (!box) return;

  __block jint previous = 0;
  __block jint current = 0;
  osui_on_main(^{
    @autoreleasepool {
      OsuiCheckTarget *target = (OsuiCheckTarget *)[box target];
      NSInteger before = [box state];
      // Off -> On, and anything else -> Off. Mixed toggles to On, which is what
      // AppKit itself does when the user clicks a mixed box.
      NSInteger next = (before == NSControlStateValueOn)
                        ? NSControlStateValueOff
                        : NSControlStateValueOn;
      [box setState:next];
      // Keep the remembered state in step with the control.
      if ([target isKindOfClass:[OsuiCheckTarget class]]) {
        target.lastState = next;
      }
      previous = osui_jni_check_state(before);
      current  = osui_jni_check_state(next);
    }
  });

  osui_fire_toggle(handle, previous, current);
}

// ---------------------------------------------------------------------------
// Toggle / switch button (NSSwitch)
//
// A switch button is a check box in all but appearance: the same on/off state
// and the same toggle event, rendered as a sliding switch. Its native control
// is an NSSwitch, which is an NSControl (not an NSButton), so it gets its own
// action target - OsuiCheckTarget messages its handle as an NSButton and cannot
// be reused. The toggle dispatch it shares with the check box (the g_toggles
// registration table, osui_fire_toggle and ToggleCallback), because a switch
// reports the same ToggleEvent.
//
// An NSSwitch carries no title and has no true mixed state: the SDK keeps a
// Mixed write as-is (discovered by the spec — a Mixed write read back as
// Mixed), but the control can only represent Off/On, so the bridge settles a
// Mixed write as On — the ticked side — which is what keeps `supportsMixedState`
// honestly false. A programmatic write re-syncs the remembered state to what
// the control now holds, so the next real toggle never reports a stale
// "previous".
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiCheckTarget), so it outlives the
// control it observes.
// ---------------------------------------------------------------------------

@interface OsuiSwitchTarget : NSObject
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h state:(NSInteger)s;
-(void)fire:(id)sender;

// The state the control held before the last reported change. Kept as a
// property so a programmatic write can update it without firing an event.
@property(nonatomic) NSInteger lastState;
@end

@implementation OsuiSwitchTarget

-(instancetype)initWithHandle:(jlong)h state:(NSInteger)s {
  if (self = [super init]) {
    self->handle = h;
    self.lastState = s;
  }
  return self;
}

// AppKit calls this when the user toggles the switch.
-(void)fire:(id)sender {
  (void)sender;
  NSSwitch *sw = (NSSwitch *)(intptr_t)self->handle;
  if (!sw) return;
  NSInteger current = [sw state];
  NSInteger previous = self.lastState;
  self.lastState = current;
  osui_fire_toggle(
      self->handle,
      osui_jni_check_state(previous),
      osui_jni_check_state(current));
}

@end

// ---------------------------------------------------------------------------
// Toggle / switch button JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSwitchButtonCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSSwitch *sw = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      sw = [[NSSwitch alloc] initWithFrame:frame];
      [sw setState:NSControlStateValueOff];

      OsuiSwitchTarget *target = [[OsuiSwitchTarget alloc]
          initWithHandle:(jlong)(intptr_t)sw state:NSControlStateValueOff];
      [sw setTarget:target];
      [sw setAction:@selector(fire:)];

      osui_attach_view(parentView, sw);
    }
  });
  return (jlong)(intptr_t)sw;
}

// A programmatic write is silent, but the remembered state still has to follow
// the control or the next real toggle would report a stale "previous". An NSSwitch
// has no true mixed state: the SDK would keep a Mixed write as-is, but the
// control can only represent Off/On, so a Mixed write is settled as On — the
// ticked side — and the remembered state is re-synced to what the control now
// holds.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetState(JNIEnv *env, jobject thiz,
    jlong handle, jint state) {
  (void)thiz;
  osui_store_vm(env);
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return;
  osui_on_main(^{
    // Mixed (2) settles as On (1): a switch has no true mixed state.
    NSInteger nsState = (state == 2) ? NSControlStateValueOn : osui_ns_check_state(state);
    [sw setState:nsState];
    OsuiSwitchTarget *target = (OsuiSwitchTarget *)[sw target];
    if ([target isKindOfClass:[OsuiSwitchTarget class]]) {
      target.lastState = [sw state];
    }
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nSwitchButtonGetState(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  __block NSInteger st = NSControlStateValueOff;
  if (sw) {
    osui_on_main(^{ st = [sw state]; });
  }
  return (jint)osui_jni_check_state(st);
}

// The switch is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  (void)env;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return;
  osui_on_main(^{
    [sw setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSwitchButtonIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [sw isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return;
  osui_on_main(^{
    [sw setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSwitchButtonIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [sw isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return;
  osui_on_main(^{
    [sw setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (sw) {
    osui_on_main(^{ frame = [sw frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Toggle / switch button: Scala toggle callback registration
// ---------------------------------------------------------------------------
// Shares the check box's registration table and ToggleCallback contract: a
// switch reports the same ToggleEvent, so both route through the same dispatch.
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetStateChangedCallback(JNIEnv *env,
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
// Test helper: toggle a switch button as if the user clicked it.
//
// This flips the state and then sends the switch's real action to its real
// target — the same method AppKit sends when the user toggles it — so
// registration and dispatch are genuinely exercised. The whole path is
// synchronous, so the caller observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSwitchButtonToggle(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  NSSwitch *sw = (NSSwitch *)(intptr_t)handle;
  if (!sw) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiSwitchTarget *target = (OsuiSwitchTarget *)[sw target];
      if (![target isKindOfClass:[OsuiSwitchTarget class]]) return;
      NSInteger before = [sw state];
      // Off -> On, and anything else -> Off.
      NSInteger next = (before == NSControlStateValueOn)
                        ? NSControlStateValueOff
                        : NSControlStateValueOn;
      [sw setState:next];
      [target fire:sw];
    }
  });
}

// ---------------------------------------------------------------------------
// Radio button group
//
// An NSButton in radio mode. AppKit groups radio buttons *natively*: buttons
// sharing a superview AND an action selector form one mutually exclusive
// group, and selecting one clears the others — even for a programmatic
// `setState:` (verified with a standalone probe on this SDK; the action's
// target is NOT part of the grouping key). Two groups hosted in the same
// window must therefore differ by selector, so every native group registers
// its own dynamically named action selector (`sel_registerName` +
// `class_addMethod`) on the shared target class. That gives every group
// unlimited, independent exclusivity without the native layer having to
// clear anything itself.
//
// Lifetime: the group is created with alloc/init and deliberately never
// released (this module is compiled without ARC, matching OsuiButtonTarget
// and OsuiCheckTarget), so it outlives its members.
// ---------------------------------------------------------------------------

@class OsuiRadioGroup;

// The action target of one radio button. AppKit calls the group's action
// selector on it when the user clicks the button; the shared handler
// (osui_handleFire:) is also reached through the dynamically added IMP.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiButtonTarget and
// OsuiCheckTarget), so it outlives the button it observes.
@interface OsuiRadioTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h state:(NSInteger)s;
- (void)osui_handleFire:(id)sender;

// The state the control held before the last reported change. Kept in step
// with the control by OsuiRadioGroup's syncMemberStates, because AppKit
// clears the other members silently.
@property(nonatomic) NSInteger lastState;
@property(nonatomic, retain) OsuiRadioGroup *group;
@end

@interface OsuiRadioGroup : NSObject

/// The superview every member button shares — half of AppKit's grouping key.
@property(nonatomic, retain) NSView *parent;
/// The action selector unique to this group — the other half of the key.
@property(nonatomic, assign) SEL action;
/// The member buttons, in creation order.
@property(nonatomic, retain) NSMutableArray *members;

- (instancetype)initWithParent:(NSView *)view action:(SEL)sel;
- (void)addMember:(NSButton *)button;
- (void)syncMemberStates;

@end

// The IMP installed for each group's dynamically registered action selector.
// Forwards to the target's shared handler; the method type "v@:@" is
// (void)self:(id)self _cmd:(SEL)_cmd sender:(id)sender.
static void osui_radio_fire_imp(id self, SEL _cmd, id sender) {
  OsuiRadioTarget *target = (OsuiRadioTarget *)self;
  [target osui_handleFire:sender];
}

// The fallback IMP, installed only if the real one could not be: a click on
// a group whose action is not implemented would raise, and a silent no-op
// cannot.
static void osui_radio_fire_noop(id self, SEL _cmd, id sender) {
  (void)self;
  (void)_cmd;
  (void)sender;
}

@implementation OsuiRadioTarget

- (instancetype)initWithHandle:(jlong)h state:(NSInteger)s {
  if (self = [super init]) {
    self->handle = h;
    self.lastState = s;
  }
  return self;
}

// Reached when the user clicks the button: the group's action selector is
// the button's action, and this handler is what it resolves to.
- (void)osui_handleFire:(id)sender {
  (void)sender;
  NSButton *button = (NSButton *)(intptr_t)self->handle;
  if (!button) return;
  @autoreleasepool {
    // The remembered pre-click state must be read BEFORE the group sync,
    // which overwrites every member's memory with the post-selection state.
    NSInteger previous = self.lastState;
    // AppKit has already cleared the group's other members by the time the
    // action is dispatched (probe-verified), so their targets' memories are
    // stale here; bring them back in step. Silent: a member cleared by the
    // group's exclusivity reports no event of its own — only the button the
    // user acted on does.
    [self.group syncMemberStates];
    NSInteger current = [button state];
    self.lastState = current;
    osui_fire_toggle(
        self->handle,
        osui_jni_check_state(previous),
        osui_jni_check_state(current));
  }
}

@end

@implementation OsuiRadioGroup

- (instancetype)initWithParent:(NSView *)view action:(SEL)sel {
  if (self = [super init]) {
    _parent = [view retain];
    _action = sel;
    _members = [[NSMutableArray alloc] init];
  }
  return self;
}

- (void)addMember:(NSButton *)button {
  if (button && [self.members indexOfObject:button] == NSNotFound) {
    [self.members addObject:button];
  }
}

// AppKit clears the group's other members silently when one is selected, so
// their targets' remembered state goes stale. This brings every member's
// memory back in step with the control. It never fires events.
- (void)syncMemberStates {
  for (NSButton *button in self.members) {
    OsuiRadioTarget *target = (OsuiRadioTarget *)[button target];
    if ([target isKindOfClass:[OsuiRadioTarget class]]) {
      target.lastState = [button state];
    }
  }
}

@end

// Registers a fresh action selector for one group and makes the shared
// target class implement it. The name is unique per process by construction,
// so no two groups ever share a selector. Must be called on the main thread
// (class mutation); group creation always is.
static SEL osui_radio_group_selector(void) {
  static int seq = 0;
  seq += 1;
  NSString *name = [NSString stringWithFormat:@"osuiRadioFire%08d:", seq];
  SEL action = sel_registerName([name UTF8String]);
  if ([OsuiRadioTarget instancesRespondToSelector:action]) return action;
  if (class_addMethod([OsuiRadioTarget class], action,
        (IMP)osui_radio_fire_imp, "v@:@")) {
    return action;
  }
  // The real handler could not be installed. Fall back to a silent no-op so
  // a click cannot crash; the group's buttons still carry state.
  if (class_addMethod([OsuiRadioTarget class], action,
        (IMP)osui_radio_fire_noop, "v@:@")) {
    return action;
  }
  return NULL;
}

// ---------------------------------------------------------------------------
// Radio group JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nRadioGroupCreate(JNIEnv *env, jobject thiz,
    jlong parent) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiRadioGroup *group = nil;
  osui_on_main(^{
    @autoreleasepool {
      if (!parentView) return;
      SEL action = osui_radio_group_selector();
      if (!action) return;
      // The members' superview is the parent container's view: every widget of
      // a container shares it (see osui_attach_view), and the grouping key
      // requires all members of a group to sit in the very same view. The
      // parent may be a window (its content view) or a panel / group box (the
      // view itself).
      NSView *container = osui_container_view(parentView);
      if (!container) return;
      group = [[OsuiRadioGroup alloc] initWithParent:container action:action];
    }
  });
  return (jlong)(intptr_t)group;
}

// ---------------------------------------------------------------------------
// Radio button JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nRadioButtonCreate(JNIEnv *env, jobject thiz,
    jlong group, jstring title, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsTitle = osui_nsstring(env, title, "Radio button");
  OsuiRadioGroup *radioGroup = (OsuiRadioGroup *)(intptr_t)group;
  __block NSButton *button = nil;
  osui_on_main(^{
    @autoreleasepool {
      if (!radioGroup) return;
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      button = [[NSButton alloc] initWithFrame:frame];
      [button setTitle:nsTitle];
      // Radio mode is what makes an NSButton render as a radio button.
      [button setButtonType:NSButtonTypeRadio];
      [button setState:NSControlStateValueOff];

      OsuiRadioTarget *target = [[OsuiRadioTarget alloc]
          initWithHandle:(jlong)(intptr_t)button state:NSControlStateValueOff];
      target.group = radioGroup;
      [button setTarget:target];
      // The group's own action selector: AppKit groups every button sharing
      // this superview and selector, and clears the others on selection.
      [button setAction:radioGroup.action];

      [radioGroup addMember:button];
      // Attached to the group's parent directly rather than through
      // osui_attach_view: the superview is the grouping key and must be
      // exactly the view every member shares.
      [radioGroup.parent addSubview:button];
    }
  });
  return (jlong)(intptr_t)button;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [button setTitle:nsTitle];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nRadioButtonGetTitle(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  __block NSString *t = @"";
  if (button) {
    osui_on_main(^{ t = [button title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

// Selecting a button natively clears the group's other members, even for a
// programmatic write (probe-verified); no callback fires, matching the
// check box's "programmatic writes stay silent" contract.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetSelected(JNIEnv *env, jobject thiz,
    jlong handle, jboolean selected) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    @autoreleasepool {
      [button setState:selected ? NSControlStateValueOn : NSControlStateValueOff];
      OsuiRadioTarget *target = (OsuiRadioTarget *)[button target];
      if ([target isKindOfClass:[OsuiRadioTarget class]] && target.group) {
        [target.group syncMemberStates];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRadioButtonIsSelected(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL on = NO;
  osui_on_main(^{ on = ([button state] == NSControlStateValueOn); });
  return (jboolean)on;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRadioButtonIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [button isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRadioButtonIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [button isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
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
// Radio button: Scala toggle callback registration
// ---------------------------------------------------------------------------
// Shares the check box's registration table and ToggleCallback contract: a
// radio reports the same ToggleEvent, so both route through the same
// dispatch. At most one registration per native handle; a NULL callback
// removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetStateChangedCallback(JNIEnv *env,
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
// Test helper: click a radio button as if the user clicked it.
//
// Unlike the check box's simulate helper, this drives AppKit's own
// `performClick:` — the real click path — so the group's exclusivity, the
// action dispatch and the Scala callback all run for genuine, not merely
// reproduced (probe-verified to work without a live event loop). The action
// — and therefore the Scala callback — runs on the main thread inside the
// dispatch below; the caller observes the result once dispatch returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateRadioClick(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  osui_store_vm(env);
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    @autoreleasepool {
      [button performClick:nil];
    }
  });
}

// ---------------------------------------------------------------------------
// Combo box (drop-down list)
//
// An NSComboBox. AppKit exposes no `selectedIndex` accessor on it, so the
// selected index is tracked here: the combo box's delegate (OsuiComboTarget)
// remembers it and fires the Scala selection callback when the user picks an
// item. A programmatic `selectItemAtIndex:` ALSO drives the delegate, so the
// delegate stays silent while the bridge makes a programmatic change (the
// `suppressEvent` flag) — programmatic writes must not fire events, the same
// contract every other stateful widget follows.
//
// Lifetime: the delegate is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the combo box
// it observes. The combo box holds its delegate as a weak `assign` reference,
// so the never-released delegate is what keeps it alive.
// ---------------------------------------------------------------------------

static void osui_fire_selection(jlong handle, jint index);

@interface OsuiComboTarget : NSObject <NSComboBoxDelegate>
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;
- (void)osui_resolveSelection;

/// The index currently selected; -1 means nothing is selected.
@property(nonatomic) NSInteger selectedIndex;
/// Set while the bridge makes a programmatic selection, so the delegate stays
/// silent for it.
@property(nonatomic) BOOL suppressEvent;
@end

@implementation OsuiComboTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _selectedIndex = -1;
    _suppressEvent = NO;
  }
  return self;
}

// AppKit calls this when the selection changes — including a programmatic
// `selectItemAtIndex:`, which the `suppressEvent` flag filters out.
//
// Two traps make the argument and the immediate read unreliable:
//   1. The argument is delivered as the `NSComboBoxSelectionDidChangeNotification`
//      itself, not the combo box, so it must not be messaged as one.
//   2. The notification is posted BEFORE AppKit writes the new selection into
//      `stringValue`, so resolving the index right here reads the stale value.
// So: operate on the combo box this target owns (via its handle) and defer the
// resolution one turn of the main run loop, by which point `stringValue` is set.
- (void)comboBoxSelectionDidChange:(NSComboBox *)sender {
  (void)sender;
  if (self.suppressEvent) return;
  g_pending_selections++;
  dispatch_async(dispatch_get_main_queue(), ^{
    @autoreleasepool {
      [self osui_resolveSelection];
    }
  });
}

// Recovers the selected index by matching the field's current value against the
// item list (NSComboBox exposes no selected-index getter) and reports it. Runs
// one turn of the main queue after the notification, by which point AppKit has
// written the settled value into `stringValue`.
- (void)osui_resolveSelection {
  @autoreleasepool {
    NSComboBox *combo = (NSComboBox *)(intptr_t)self->handle;
    if (combo) {
      NSString *value = [combo stringValue];
      NSInteger index = -1;
      NSInteger count = [combo numberOfItems];
      for (NSInteger i = 0; i < count; i++) {
        if ([[combo itemObjectValueAtIndex:i] isEqual:value]) {
          index = i;
          break;
        }
      }
      self.selectedIndex = index;
      osui_fire_selection(self->handle, (jint)index);
    }
    g_pending_selections--;
  }
}

@end

// Dispatch a selection to the Scala callback registered for `handle`.
static void osui_fire_selection(jlong handle, jint index) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_selectionCount; i++) {
    if (g_selections[i].handle == handle) { cb = g_selections[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID selectionMethod = NULL;   // SelectionCallback.onSelectionChanged(I)V
  if (selectionMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/SelectionCallback");
    if (decl) selectionMethod = (*je)->GetMethodID(je, decl, "onSelectionChanged", "(I)V");
  }

  if (selectionMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, selectionMethod, (jint)index);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Combo box JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nComboBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSComboBox *combo = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      combo = [[NSComboBox alloc] initWithFrame:frame];
      OsuiComboTarget *target = [[OsuiComboTarget alloc]
          initWithHandle:(jlong)(intptr_t)combo];
      [combo setDelegate:target];
      osui_attach_view(parentView, combo);
    }
  });
  return (jlong)(intptr_t)combo;
}

// Replaces the whole item list. The Java String[] is converted to an immutable
// NSArray on this thread (the JNI env belongs to it), then handed to the combo
// box on the main thread. Changing the list invalidates the old selection.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetItems(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray items) {
  (void)thiz;
  osui_store_vm(env);
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return;

  NSMutableArray *tmp = [NSMutableArray array];
  jsize count = items ? (*env)->GetArrayLength(env, items) : 0;
  for (jsize i = 0; i < count; i++) {
    jstring element = (jstring)(*env)->GetObjectArrayElement(env, items, i);
    [tmp addObject:osui_nsstring(env, element, "")];
    if (element) (*env)->DeleteLocalRef(env, element);
  }
  NSArray *nsItems = [[NSArray alloc] initWithArray:tmp];   // retained; we own it

  osui_on_main(^{
    @autoreleasepool {
      [combo removeAllItems];
      [combo addItemsWithObjectValues:nsItems];
      OsuiComboTarget *target = (OsuiComboTarget *)[combo delegate];
      if ([target isKindOfClass:[OsuiComboTarget class]]) {
        target.selectedIndex = -1;
      }
    }
  });

  [nsItems release];   // balance the alloc above
}

// Returns the current list as a java.lang.String[]. The values are read on the
// main thread (AppKit is not thread-safe) one at a time and converted here.
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nComboBoxGetItems(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;

  __block NSInteger count = 0;
  if (combo) {
    osui_on_main(^{ count = [combo numberOfItems]; });
  }

  jclass stringClass = (*env)->FindClass(env, "java/lang/String");
  jobjectArray result = (*env)->NewObjectArray(env, (jsize)count, stringClass, NULL);
  for (NSInteger i = 0; i < count; i++) {
    __block NSString *item = nil;
    if (combo) {
      osui_on_main(^{ item = [combo itemObjectValueAtIndex:i]; });
    }
    const char *utf8 = item ? [item UTF8String] : "";
    jstring element = (*env)->NewStringUTF(env, utf8);
    if (result) {
      (*env)->SetObjectArrayElement(env, result, i, element);
    }
    if (element) (*env)->DeleteLocalRef(env, element);
  }
  return result;
}

// Selects an item without firing an event: the delegate consults the
// `suppressEvent` flag, so a programmatic write stays silent. An out-of-range
// index is ignored, matching the radio group.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiComboTarget *target = (OsuiComboTarget *)[combo delegate];
      if (![target isKindOfClass:[OsuiComboTarget class]]) return;
      if (index < 0 || index >= [combo numberOfItems]) return;
      target.suppressEvent = YES;
      [combo selectItemAtIndex:index];
      target.suppressEvent = NO;
      target.selectedIndex = index;
    }
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nComboBoxGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return -1;
  __block jint index = -1;
  osui_on_main(^{
    OsuiComboTarget *target = (OsuiComboTarget *)[combo delegate];
    if ([target isKindOfClass:[OsuiComboTarget class]]) {
      index = (jint)target.selectedIndex;
    }
  });
  return index;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetEditable(JNIEnv *env, jobject thiz,
    jlong handle, jboolean editable) {
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return;
  osui_on_main(^{
    [combo setEditable:(BOOL)editable];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nComboBoxIsEditable(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return JNI_FALSE;
  __block BOOL e = NO;
  osui_on_main(^{ e = [combo isEditable]; });
  return (jboolean)e;
}

// The field's current value: the selected item, or typed text when editable.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [combo setStringValue:nsText];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nComboBoxGetText(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  __block NSString *t = @"";
  if (combo) {
    osui_on_main(^{ t = [combo stringValue]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return;
  osui_on_main(^{
    [combo setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nComboBoxIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [combo isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return;
  osui_on_main(^{
    [combo setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nComboBoxIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [combo isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return;
  osui_on_main(^{
    [combo setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (combo) {
    osui_on_main(^{ frame = [combo frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Combo box: Scala selection callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_selectionCount; i++) {
    if (g_selections[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_selections[slot].callback) (*env)->DeleteGlobalRef(env, g_selections[slot].callback);
      if (g_selections[slot].cls)      (*env)->DeleteGlobalRef(env, g_selections[slot].cls);
      if (slot != g_selectionCount - 1) g_selections[slot] = g_selections[g_selectionCount - 1];
      memset(&g_selections[g_selectionCount - 1], 0, sizeof(OsuiSelectionReg));
      g_selectionCount--;
    }
  } else {
    if (slot < 0) {
      if (g_selectionCount == g_selectionCap) {
        int newCap = g_selectionCap ? g_selectionCap * 2 : 16;
        OsuiSelectionReg *grown = (OsuiSelectionReg *)realloc(g_selections,
            (size_t)newCap * sizeof(OsuiSelectionReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_selections   = grown;
        g_selectionCap = newCap;
      }
      slot = g_selectionCount++;
      memset(&g_selections[slot], 0, sizeof(OsuiSelectionReg));
    }
    if (g_selections[slot].callback) (*env)->DeleteGlobalRef(env, g_selections[slot].callback);
    if (g_selections[slot].cls)      (*env)->DeleteGlobalRef(env, g_selections[slot].cls);
    g_selections[slot].handle   = handle;
    g_selections[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_selections[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: select an item as if the user picked it from the drop-down.
//
// This drives AppKit's real selection path (`selectItemAtIndex:`), which fires
// the delegate, which fires the Scala callback — so the registration and
// dispatch logic is genuinely exercised rather than bypassed. The delegate's
// `suppressEvent` flag is cleared so the event is reported, exactly as a user
// pick would be.
//
// The delegate defers the index resolution one turn of the main queue (AppKit
// posts the selection notification before it writes the settled value into
// `stringValue`), so this helper drains on the pending count afterwards — off
// the main thread only, where draining cannot deadlock the queue — bounded so
// a selection the OS refuses to deliver cannot wedge the caller. The caller
// therefore observes the event synchronously, as with every other widget.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateComboBoxSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSComboBox *combo = (NSComboBox *)(intptr_t)handle;
  if (!combo) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiComboTarget *target = (OsuiComboTarget *)[combo delegate];
      if ([target isKindOfClass:[OsuiComboTarget class]]) {
        target.suppressEvent = NO;
      }
      if (index >= 0 && index < [combo numberOfItems]) {
        [combo selectItemAtIndex:index];
      }
    }
  });
  if (![NSThread isMainThread]) {
    NSDate *deadline = [NSDate dateWithTimeIntervalSinceNow:1.0];
    while (g_pending_selections > 0 && [deadline timeIntervalSinceNow] > 0) {
      usleep(1000);
    }
  }
}

// ---------------------------------------------------------------------------
// List box (single-column NSTableView)
//
// AppKit has no dedicated list-box control; a single-column NSTableView is
// the idiomatic equivalent (and the same foundation the table/grid item will
// build on). The target below is the list's data source AND delegate: it owns
// the item list, and fires the Scala selection callback when the user picks
// an item. A programmatic `selectRowIndexes:` ALSO drives the delegate, so
// the delegate stays silent while the bridge makes a programmatic change (the
// `suppressEvent` flag) — programmatic writes must not fire events, the same
// contract every other stateful widget follows.
//
// Unlike the combo box, no deferral is needed: AppKit updates the table's
// `selectedRow` BEFORE it posts the selection-changed notification (verified
// with a standalone probe), so the delegate reads the settled index
// synchronously. The delegate's argument is the notification itself; the
// table view is its `object`.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the table
// box it serves. The table holds its data source and delegate as weak
// `assign` references, so the never-released target is what keeps them alive.
// ---------------------------------------------------------------------------

@interface OsuiListBoxTarget : NSObject <NSTableViewDataSource, NSTableViewDelegate>
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The list's contents; the data source reads this on every repaint.
@property(nonatomic, retain) NSArray<NSString *> *items;
/// The scroll view the table is embedded in. Geometry and visibility are
/// applied to it; retained for the list box's lifetime.
@property(nonatomic, retain) NSScrollView *scrollView;
/// Set while the bridge makes a programmatic selection, so the delegate stays
/// silent for it.
@property(nonatomic) BOOL suppressEvent;
@end

@implementation OsuiListBoxTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _items = [@[] retain];
    _suppressEvent = NO;
  }
  return self;
}

// --- data source: the table paints one row per item -----------------------
- (NSInteger)numberOfRowsInTableView:(NSTableView *)tableView {
  (void)tableView;
  return (NSInteger)self.items.count;
}

- (id)tableView:(NSTableView *)tableView
    objectValueForTableColumn:(NSTableColumn *)tableColumn
                          row:(NSInteger)row {
  (void)tableColumn;
  NSArray<NSString *> *items = self.items;
  if (row < 0 || row >= (NSInteger)items.count) return nil;
  return items[(NSUInteger)row];
}

// --- delegate: the user picked an item -------------------------------------
// AppKit posts this after writing the new `selectedRow`, so the index is read
// straight off the table and reported; no deferral, no value matching.
- (void)tableViewSelectionDidChange:(NSNotification *)note {
  if (self.suppressEvent) return;
  id object = [note object];
  if (![object isKindOfClass:[NSTableView class]]) return;
  NSTableView *table = (NSTableView *)object;
  if ((jlong)(intptr_t)table != self->handle) return;
  @autoreleasepool {
    osui_fire_selection(self->handle, (jint)table.selectedRow);
  }
}

@end

// The target for the list box with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always
// the case inside an osui_on_main block.
static OsuiListBoxTarget *osui_list_target(jlong handle) {
  if (!g_listTargets) return NULL;
  OsuiListBoxTarget *t = g_listTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiListBoxTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// List box JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nListBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSTableView *table = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      table = [[NSTableView alloc] initWithFrame:frame];
      NSTableColumn *col = [[NSTableColumn alloc] initWithIdentifier:@"osui-item"];
      [col setWidth:(CGFloat)w];
      [table addTableColumn:col];
      [table setHeaderView:nil];   // a list box has no column header

      OsuiListBoxTarget *target =
          [[OsuiListBoxTarget alloc] initWithHandle:(jlong)(intptr_t)table];
      [table setDataSource:target];
      [table setDelegate:target];

      // The scroll view is the widget the user sees: a bezel border plus a
      // vertical scroller for lists that outgrow the frame. Geometry and
      // visibility are applied to it.
      NSScrollView *scroll = [[NSScrollView alloc] initWithFrame:frame];
      [scroll setDocumentView:table];
      [scroll setHasVerticalScroller:YES];
      [scroll setHasHorizontalScroller:NO];
      [scroll setBorderType:NSBezelBorder];
      target.scrollView = scroll;

      if (!g_listTargets) g_listTargets = [[NSMutableDictionary alloc] init];
      g_listTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)table]] = target;

      osui_attach_view(parentView, scroll);
    }
  });
  return (jlong)(intptr_t)table;
}

// Replaces the whole item list and reloads the table. A replaced list starts
// with nothing selected: reloadData keeps an in-range selection by itself, so
// the function deselects explicitly (silently) after the reload. The Java
// String[] is converted to an immutable NSArray on this thread (the JNI env
// belongs to it), then handed to the list box on the main thread.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetItems(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray items) {
  (void)thiz;
  osui_store_vm(env);
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;

  NSMutableArray *tmp = [NSMutableArray array];
  jsize count = items ? (*env)->GetArrayLength(env, items) : 0;
  for (jsize i = 0; i < count; i++) {
    jstring element = (jstring)(*env)->GetObjectArrayElement(env, items, i);
    [tmp addObject:osui_nsstring(env, element, "")];
    if (element) (*env)->DeleteLocalRef(env, element);
  }
  NSArray *nsItems = [[NSArray alloc] initWithArray:tmp];   // retained; we own it

  osui_on_main(^{
    @autoreleasepool {
      OsuiListBoxTarget *target = osui_list_target(handle);
      if (!target) return;
      target.items = nsItems;
      [table reloadData];
      // reloadData KEEPS the selection when the selected row is still in range
      // (verified with a standalone probe), but a replaced list must start with
      // nothing selected. deselectAll: drives the delegate, so suppress the
      // event for this programmatic clear.
      if (table.selectedRow >= 0) {
        target.suppressEvent = YES;
        [table deselectAll:nil];
        target.suppressEvent = NO;
      }
    }
  });

  [nsItems release];   // balance the alloc above
}

// Returns the current list as a java.lang.String[]. The values are read on the
// main thread (AppKit is not thread-safe) one at a time and converted here.
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nListBoxGetItems(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block NSArray *items = nil;
  osui_on_main(^{
    OsuiListBoxTarget *target = osui_list_target(handle);
    if (target) items = target.items;
  });

  jsize count = items ? (jsize)[items count] : 0;
  jclass stringClass = (*env)->FindClass(env, "java/lang/String");
  jobjectArray result = (*env)->NewObjectArray(env, count, stringClass, NULL);
  for (jsize i = 0; i < count; i++) {
    __block NSString *element = nil;
    if (items) {
      osui_on_main(^{ element = [items objectAtIndex:i]; });
    }
    const char *utf8 = element ? [element UTF8String] : "";
    jstring jstr = (*env)->NewStringUTF(env, utf8);
    if (result) {
      (*env)->SetObjectArrayElement(env, result, i, jstr);
    }
    if (jstr) (*env)->DeleteLocalRef(env, jstr);
  }
  return result;
}

// Selects an item without firing an event: the delegate consults the
// `suppressEvent` flag, so a programmatic write stays silent. An out-of-range
// index is ignored, matching the combo box and the radio group.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiListBoxTarget *target = osui_list_target(handle);
      if (!target) return;
      if (index < 0 || index >= (NSInteger)target.items.count) return;
      target.suppressEvent = YES;
      [table selectRowIndexes:[NSIndexSet indexSetWithIndex:index]
           byExtendingSelection:NO];
      target.suppressEvent = NO;
    }
  });
}

// The table's `selectedRow` is authoritative and already settled: AppKit
// writes it before it posts the selection-changed notification.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nListBoxGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return -1;
  __block jint index = -1;
  osui_on_main(^{
    index = (jint)table.selectedRow;
  });
  return index;
}

// The table is an NSControl, so it carries its own enabled switch — unlike
// the text views, which have none.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;
  osui_on_main(^{
    [table setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nListBoxIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [table isEnabled]; });
  return (jboolean)e;
}

// Visibility is applied to the scroll view: it is the widget on screen, so
// hiding it hides the bezel, the scroller and the rows together.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  osui_on_main(^{
    @autoreleasepool {
      OsuiListBoxTarget *target = osui_list_target(handle);
      if (target && target.scrollView) {
        [target.scrollView setHidden:!(BOOL)visible];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nListBoxIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL hidden = YES;
  osui_on_main(^{
    OsuiListBoxTarget *target = osui_list_target(handle);
    hidden = (target && target.scrollView) ? [target.scrollView isHidden] : YES;
  });
  return (jboolean)!hidden;
}

// Geometry is applied to the scroll view; the single column is widened to the
// new frame width so the list keeps filling its widget.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiListBoxTarget *target = osui_list_target(handle);
      if (target && target.scrollView) {
        [target.scrollView setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
      }
      for (NSTableColumn *col in [table tableColumns]) {
        [col setWidth:(CGFloat)w];
      }
    }
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  osui_on_main(^{
    OsuiListBoxTarget *target = osui_list_target(handle);
    if (target && target.scrollView) frame = [target.scrollView frame];
  });

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// List box: Scala selection callback registration
// ---------------------------------------------------------------------------
// Shares the combo box's registration table and SelectionCallback contract: a
// list box reports the same SelectionChangeEvent, so both route through the
// same dispatch. At most one registration per native handle; a NULL callback
// removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_selectionCount; i++) {
    if (g_selections[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_selections[slot].callback) (*env)->DeleteGlobalRef(env, g_selections[slot].callback);
      if (g_selections[slot].cls)      (*env)->DeleteGlobalRef(env, g_selections[slot].cls);
      if (slot != g_selectionCount - 1) g_selections[slot] = g_selections[g_selectionCount - 1];
      memset(&g_selections[g_selectionCount - 1], 0, sizeof(OsuiSelectionReg));
      g_selectionCount--;
    }
  } else {
    if (slot < 0) {
      if (g_selectionCount == g_selectionCap) {
        int newCap = g_selectionCap ? g_selectionCap * 2 : 16;
        OsuiSelectionReg *grown = (OsuiSelectionReg *)realloc(g_selections,
            (size_t)newCap * sizeof(OsuiSelectionReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_selections   = grown;
        g_selectionCap = newCap;
      }
      slot = g_selectionCount++;
      memset(&g_selections[slot], 0, sizeof(OsuiSelectionReg));
    }
    if (g_selections[slot].callback) (*env)->DeleteGlobalRef(env, g_selections[slot].callback);
    if (g_selections[slot].cls)      (*env)->DeleteGlobalRef(env, g_selections[slot].cls);
    g_selections[slot].handle   = handle;
    g_selections[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_selections[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: select an item as if the user picked it from the list.
//
// This drives AppKit's real selection path (`selectRowIndexes:`), which fires
// the delegate, which fires the Scala callback — so the registration and
// dispatch logic is genuinely exercised rather than bypassed. The delegate's
// `suppressEvent` flag is cleared so the event is reported, exactly as a user
// pick would be. Unlike the combo box the whole path is synchronous (the
// table's `selectedRow` is settled by the time the delegate runs), so the
// caller observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateListBoxSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiListBoxTarget *target = osui_list_target(handle);
      if (target) {
        target.suppressEvent = NO;
      }
      if (target && index >= 0 && index < (NSInteger)target.items.count) {
        [table selectRowIndexes:[NSIndexSet indexSetWithIndex:index]
             byExtendingSelection:NO];
      }
    }
  });
}

// ---------------------------------------------------------------------------
// Slider (NSSlider)
//
// A slider reports value changes through its target/action mechanism: AppKit
// sends the action to the target whenever the user moves the knob (on every
// intermediate value while `continuous`, once on release otherwise). A
// programmatic `setDoubleValue:` does NOT send the action (verified with a
// standalone probe), so programmatic writes are silent by default — but the
// target still has to remember the last value, so the next user move can
// report the value it replaced. Programmatic writes update that memory
// silently, the same way the text field keeps `lastValue` in step.
//
// The action method below is the real AppKit action method; the simulate
// helper sends it directly (AppKit offers no headless "drag the knob" API),
// so registration and dispatch are genuinely exercised.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the slider
// it serves. The slider holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

static void osui_fire_value_change(jlong handle, jdouble oldValue, jdouble newValue);

@interface OsuiSliderTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h value:(double)v;

/// The value the control held before the current change; the action reports it
/// as the replaced value.
@property(nonatomic) double lastValue;

/// The real AppKit action method: sent by AppKit when the user moves the knob.
- (void)osuiSliderAction:(NSSlider *)sender;
@end

@implementation OsuiSliderTarget

- (instancetype)initWithHandle:(jlong)h value:(double)v {
  if (self = [super init]) {
    self->handle = h;
    _lastValue = v;
  }
  return self;
}

- (void)osuiSliderAction:(NSSlider *)sender {
  double current = sender.doubleValue;
  double previous = self.lastValue;
  self.lastValue = current;
  osui_fire_value_change(self->handle, previous, current);
}

@end

// The target for the slider with the given handle, or NULL. Must be called on
// the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiSliderTarget *osui_slider_target(jlong handle) {
  if (!g_sliderTargets) return NULL;
  OsuiSliderTarget *t = g_sliderTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiSliderTarget class]] ? t : NULL;
}

// Dispatch a value change to the Scala callback registered for `handle`.
static void osui_fire_value_change(jlong handle, jdouble oldValue, jdouble newValue) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_valueCount; i++) {
    if (g_values[i].handle == handle) { cb = g_values[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID valueMethod = NULL;   // ValueCallback.onValueChanged(DD)V
  if (valueMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/ValueCallback");
    if (decl) valueMethod = (*je)->GetMethodID(je, decl, "onValueChanged", "(DD)V");
  }

  if (valueMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, valueMethod, (jdouble)oldValue, (jdouble)newValue);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Slider JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSliderCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSSlider *slider = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      slider = [[NSSlider alloc] initWithFrame:frame];
      OsuiSliderTarget *target = [[OsuiSliderTarget alloc]
          initWithHandle:(jlong)(intptr_t)slider value:slider.doubleValue];
      [slider setTarget:target];
      [slider setAction:@selector(osuiSliderAction:)];

      if (!g_sliderTargets) g_sliderTargets = [[NSMutableDictionary alloc] init];
      g_sliderTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)slider]] = target;

      osui_attach_view(parentView, slider);
    }
  });
  return (jlong)(intptr_t)slider;
}

// The range round-trips on the control. A range change can move the current
// value (AppKit clamps it into the new range), so the remembered last value
// follows whatever the control now holds — the next user move must report the
// value it actually replaced.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetMinValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble min) {
  (void)thiz;
  osui_store_vm(env);
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setMinValue:(double)min];
    OsuiSliderTarget *target = osui_slider_target(handle);
    if (target) target.lastValue = slider.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSliderGetMinValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = slider.minValue; });
  return (jdouble)v;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetMaxValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble max) {
  (void)thiz;
  osui_store_vm(env);
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setMaxValue:(double)max];
    OsuiSliderTarget *target = osui_slider_target(handle);
    if (target) target.lastValue = slider.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSliderGetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = slider.maxValue; });
  return (jdouble)v;
}

// A programmatic write is silent (AppKit sends no action for it), but the
// remembered value still has to follow the control or the next user move would
// report a stale "old". An out-of-range value is clamped into the range by
// AppKit itself, not ignored.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value) {
  (void)thiz;
  osui_store_vm(env);
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setDoubleValue:(double)value];
    OsuiSliderTarget *target = osui_slider_target(handle);
    if (target) target.lastValue = slider.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSliderGetValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = slider.doubleValue; });
  return (jdouble)v;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetVertical(JNIEnv *env, jobject thiz,
    jlong handle, jboolean vertical) {
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setVertical:(BOOL)vertical];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSliderIsVertical(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return JNI_FALSE;
  __block BOOL v = NO;
  osui_on_main(^{ v = [slider isVertical]; });
  return (jboolean)v;
}

// Tick marks are visual guidance; the count round-trips on the control.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetNumberOfTickMarks(JNIEnv *env,
    jobject thiz, jlong handle, jint count) {
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setNumberOfTickMarks:(NSInteger)count];
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nSliderGetNumberOfTickMarks(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return 0;
  __block NSInteger n = 0;
  osui_on_main(^{ n = [slider numberOfTickMarks]; });
  return (jint)n;
}

// The slider is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSliderIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [slider isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSliderIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [slider isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    [slider setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (slider) {
    osui_on_main(^{ frame = [slider frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Slider: Scala value-change callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetValueChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_valueCount; i++) {
    if (g_values[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_values[slot].callback) (*env)->DeleteGlobalRef(env, g_values[slot].callback);
      if (g_values[slot].cls)      (*env)->DeleteGlobalRef(env, g_values[slot].cls);
      if (slot != g_valueCount - 1) g_values[slot] = g_values[g_valueCount - 1];
      memset(&g_values[g_valueCount - 1], 0, sizeof(OsuiValueReg));
      g_valueCount--;
    }
  } else {
    if (slot < 0) {
      if (g_valueCount == g_valueCap) {
        int newCap = g_valueCap ? g_valueCap * 2 : 16;
        OsuiValueReg *grown = (OsuiValueReg *)realloc(g_values,
            (size_t)newCap * sizeof(OsuiValueReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_values   = grown;
        g_valueCap = newCap;
      }
      slot = g_valueCount++;
      memset(&g_values[slot], 0, sizeof(OsuiValueReg));
    }
    if (g_values[slot].callback) (*env)->DeleteGlobalRef(env, g_values[slot].callback);
    if (g_values[slot].cls)      (*env)->DeleteGlobalRef(env, g_values[slot].cls);
    g_values[slot].handle   = handle;
    g_values[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_values[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: move the knob to `value` as if the user dragged it there.
//
// This sets the value through the real control (clamped by AppKit) and then
// sends the slider's real action to its real target — the same method AppKit
// sends when the user moves the knob — so registration and dispatch are
// genuinely exercised. The whole path is synchronous, so the caller observes
// the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSliderChange(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value) {
  (void)thiz;
  osui_store_vm(env);
  NSSlider *slider = (NSSlider *)(intptr_t)handle;
  if (!slider) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiSliderTarget *target = osui_slider_target(handle);
      if (!target) return;
      [slider setDoubleValue:(double)value];
      [target osuiSliderAction:slider];
    }
  });
}

// ---------------------------------------------------------------------------
// Progress bar (NSProgressIndicator)
//
// A progress bar is display-only: it fires no events, so there is no callback
// registration and no simulate helper. Two AppKit behaviours shape the bridge
// (both verified with standalone probes):
//
// 1. NSProgressIndicator is an NSView, NOT an NSControl — it has no native
//    enabled state. The user's enabled intent is therefore remembered on a
//    target and round-tripped, the same way the text views remember their
//    editable/enabled switches; there is no native switch to apply it to.
// 2. A freshly created indicator is INDETERMINATE by default. The bridge
//    creates it determinate (the common case, and what makes `value`
//    meaningful from the start) and pairs setIndeterminate: with
//    startAnimation:/stopAnimation: so an indeterminate bar actually shows
//    motion. Both animation calls are safe with no run loop, and an
//    un-stopped animation thread does not keep the process alive.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the bar it
// serves.
// ---------------------------------------------------------------------------

@interface OsuiProgressBarTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The user's enabled intent; the control has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;
@end

@implementation OsuiProgressBarTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _userEnabled = YES;
  }
  return self;
}

@end

// The target for the progress bar with the given handle, or NULL. Must be
// called on the main thread (the dictionary is main-thread only), which is
// always the case inside an osui_on_main block.
static OsuiProgressBarTarget *osui_progress_target(jlong handle) {
  if (!g_progressTargets) return NULL;
  OsuiProgressBarTarget *t = g_progressTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiProgressBarTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Progress bar JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nProgressBarCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSProgressIndicator *bar = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      bar = [[NSProgressIndicator alloc] initWithFrame:frame];
      // A freshly created indicator is indeterminate by default; the bridge
      // starts determinate so `value` is meaningful from the outset.
      [bar setIndeterminate:NO];
      [bar setStyle:NSProgressIndicatorStyleBar];

      OsuiProgressBarTarget *target =
          [[OsuiProgressBarTarget alloc] initWithHandle:(jlong)(intptr_t)bar];

      if (!g_progressTargets) g_progressTargets = [[NSMutableDictionary alloc] init];
      g_progressTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)bar]] = target;

      osui_attach_view(parentView, bar);
    }
  });
  return (jlong)(intptr_t)bar;
}

// The range round-trips on the control.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetMinValue(JNIEnv *env,
    jobject thiz, jlong handle, jdouble min) {
  (void)thiz;
  osui_store_vm(env);
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setMinValue:(double)min];
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nProgressBarGetMinValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = bar.minValue; });
  return (jdouble)v;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle, jdouble max) {
  (void)thiz;
  osui_store_vm(env);
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setMaxValue:(double)max];
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nProgressBarGetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = bar.maxValue; });
  return (jdouble)v;
}

// A programmatic write moves the bar; an out-of-range value is clamped into
// the range by AppKit itself, not ignored. The bar fires no events, so there
// is nothing to suppress and no remembered value to keep in step.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value) {
  (void)thiz;
  osui_store_vm(env);
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setDoubleValue:(double)value];
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nProgressBarGetValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = bar.doubleValue; });
  return (jdouble)v;
}

// Setting indeterminate also starts/stops the native animation, so an
// indeterminate bar actually shows motion. Both calls are safe with no run
// loop (verified with a standalone probe).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetIndeterminate(JNIEnv *env,
    jobject thiz, jlong handle, jboolean indeterminate) {
  (void)thiz;
  osui_store_vm(env);
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setIndeterminate:(BOOL)indeterminate];
    if (indeterminate) {
      [bar startAnimation:nil];
    } else {
      [bar stopAnimation:nil];
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nProgressBarIsIndeterminate(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return JNI_FALSE;
  __block BOOL v = NO;
  osui_on_main(^{ v = [bar isIndeterminate]; });
  return (jboolean)v;
}

// The control has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the target.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiProgressBarTarget *target = osui_progress_target(handle);
    if (target) target.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nProgressBarIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiProgressBarTarget *target = osui_progress_target(handle);
    e = target ? target.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nProgressBarIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [bar isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSProgressIndicator *bar = (NSProgressIndicator *)(intptr_t)handle;
  if (bar) {
    osui_on_main(^{ frame = [bar frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Spin box / numeric stepper (NSStepper)
//
// An NSStepper reports value changes through its target/action mechanism,
// exactly like the slider: AppKit sends the action when the user steps the
// value, and never for a programmatic `setDoubleValue:` (verified with a
// standalone probe). The bridge therefore keeps an OsuiSpinBoxTarget as the
// control's action target; its `osuiSpinBoxAction:` is the real AppKit action
// method, and it remembers the last value so the event can carry both the
// replaced and the new one. Programmatic writes update that memory silently.
//
// The value-change dispatch (the g_values registration table and
// osui_fire_value_change) is shared with the slider: a spin box reports the
// same NumericChangeEvent, so both route through the same dispatch.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the spin box
// it serves. The control holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

@interface OsuiSpinBoxTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h value:(double)v;

/// The value the control held before the current change; the action reports it
/// as the replaced value.
@property(nonatomic) double lastValue;

/// The real AppKit action method: sent by AppKit when the user steps the value.
- (void)osuiSpinBoxAction:(NSStepper *)sender;
@end

@implementation OsuiSpinBoxTarget

- (instancetype)initWithHandle:(jlong)h value:(double)v {
  if (self = [super init]) {
    self->handle = h;
    _lastValue = v;
  }
  return self;
}

- (void)osuiSpinBoxAction:(NSStepper *)sender {
  double current = sender.doubleValue;
  double previous = self.lastValue;
  self.lastValue = current;
  osui_fire_value_change(self->handle, previous, current);
}

@end

// The target for the spin box with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiSpinBoxTarget *osui_spin_target(jlong handle) {
  if (!g_spinTargets) return NULL;
  OsuiSpinBoxTarget *t = g_spinTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiSpinBoxTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Spin box JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSpinBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSStepper *spin = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      spin = [[NSStepper alloc] initWithFrame:frame];
      OsuiSpinBoxTarget *target = [[OsuiSpinBoxTarget alloc]
          initWithHandle:(jlong)(intptr_t)spin value:spin.doubleValue];
      [spin setTarget:target];
      [spin setAction:@selector(osuiSpinBoxAction:)];

      if (!g_spinTargets) g_spinTargets = [[NSMutableDictionary alloc] init];
      g_spinTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)spin]] = target;

      osui_attach_view(parentView, spin);
    }
  });
  return (jlong)(intptr_t)spin;
}

// The range and step round-trip on the control. A range change can move the
// current value (AppKit clamps it into the new range), so the remembered last
// value follows whatever the control now holds — the next user step must report
// the value it actually replaced.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetMinValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble min) {
  (void)thiz;
  osui_store_vm(env);
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setMinValue:(double)min];
    OsuiSpinBoxTarget *target = osui_spin_target(handle);
    if (target) target.lastValue = spin.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetMinValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = spin.minValue; });
  return (jdouble)v;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetMaxValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble max) {
  (void)thiz;
  osui_store_vm(env);
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setMaxValue:(double)max];
    OsuiSpinBoxTarget *target = osui_spin_target(handle);
    if (target) target.lastValue = spin.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = spin.maxValue; });
  return (jdouble)v;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetIncrement(JNIEnv *env, jobject thiz,
    jlong handle, jdouble increment) {
  (void)thiz;
  osui_store_vm(env);
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setIncrement:(double)increment];
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetIncrement(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = spin.increment; });
  return (jdouble)v;
}

// A programmatic write is silent (AppKit sends no action for it), but the
// remembered value still has to follow the control or the next user step would
// report a stale "old". An out-of-range value is clamped into the range by
// AppKit itself, not ignored.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value) {
  (void)thiz;
  osui_store_vm(env);
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setDoubleValue:(double)value];
    OsuiSpinBoxTarget *target = osui_spin_target(handle);
    if (target) target.lastValue = spin.doubleValue;
  });
}

JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return 0.0;
  __block double v = 0.0;
  osui_on_main(^{ v = spin.doubleValue; });
  return (jdouble)v;
}

// The stepper is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSpinBoxIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [spin isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSpinBoxIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [spin isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    [spin setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (spin) {
    osui_on_main(^{ frame = [spin frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Spin box: Scala value-change callback registration
// ---------------------------------------------------------------------------
// Shares the slider's registration table and ValueCallback contract: a spin
// box reports the same NumericChangeEvent, so both route through the same
// dispatch. At most one registration per native handle; a NULL callback removes
// it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetValueChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_valueCount; i++) {
    if (g_values[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_values[slot].callback) (*env)->DeleteGlobalRef(env, g_values[slot].callback);
      if (g_values[slot].cls)      (*env)->DeleteGlobalRef(env, g_values[slot].cls);
      if (slot != g_valueCount - 1) g_values[slot] = g_values[g_valueCount - 1];
      memset(&g_values[g_valueCount - 1], 0, sizeof(OsuiValueReg));
      g_valueCount--;
    }
  } else {
    if (slot < 0) {
      if (g_valueCount == g_valueCap) {
        int newCap = g_valueCap ? g_valueCap * 2 : 16;
        OsuiValueReg *grown = (OsuiValueReg *)realloc(g_values,
            (size_t)newCap * sizeof(OsuiValueReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_values   = grown;
        g_valueCap = newCap;
      }
      slot = g_valueCount++;
      memset(&g_values[slot], 0, sizeof(OsuiValueReg));
    }
    if (g_values[slot].callback) (*env)->DeleteGlobalRef(env, g_values[slot].callback);
    if (g_values[slot].cls)      (*env)->DeleteGlobalRef(env, g_values[slot].cls);
    g_values[slot].handle   = handle;
    g_values[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_values[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: step the value to `value` as if the user stepped it there.
//
// This sets the value through the real control (clamped by AppKit) and then
// sends the control's real action to its real target — the same method AppKit
// sends when the user steps the value — so registration and dispatch are
// genuinely exercised. The whole path is synchronous, so the caller observes
// the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSpinBoxChange(JNIEnv *env,
    jobject thiz, jlong handle, jdouble value) {
  (void)thiz;
  osui_store_vm(env);
  NSStepper *spin = (NSStepper *)(intptr_t)handle;
  if (!spin) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiSpinBoxTarget *target = osui_spin_target(handle);
      if (!target) return;
      [spin setDoubleValue:(double)value];
      [target osuiSpinBoxAction:spin];
    }
  });
}

// ---------------------------------------------------------------------------
// Date picker (NSDatePicker)
//
// A date picker reports value changes through its target/action mechanism,
// exactly like the slider and the spin box: AppKit sends the action when the
// user picks an instant, and never for a programmatic `setDateValue:`
// (verified with a standalone probe). The bridge therefore keeps an
// OsuiDatePickerTarget as the control's action target; its
// `osuiDatePickerAction:` is the real AppKit action method, and it remembers
// the last instant so the event can carry both the replaced and the new one.
// Programmatic writes update that memory silently.
//
// The picked instant is carried as epoch milliseconds, which round-trip exactly
// through NSDate (verified with a standalone probe) — a wall-clock date would
// depend on the picker's calendar and time zone. The date-change dispatch (the
// g_dates registration table and osui_fire_date_change) is separate from the
// slider's value dispatch because the payload is a Long, not a Double.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the picker it
// serves. The control holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

static void osui_fire_date_change(jlong handle, jlong oldValue, jlong newValue);

@interface OsuiDatePickerTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h millis:(long long)v;

/// The instant the control held before the current change; the action reports
/// it as the replaced instant.
@property(nonatomic) long long lastMillis;

/// The real AppKit action method: sent by AppKit when the user picks an instant.
- (void)osuiDatePickerAction:(NSDatePicker *)sender;
@end

@implementation OsuiDatePickerTarget

- (instancetype)initWithHandle:(jlong)h millis:(long long)v {
  if (self = [super init]) {
    self->handle = h;
    _lastMillis = v;
  }
  return self;
}

- (void)osuiDatePickerAction:(NSDatePicker *)sender {
  long long current = (long long)([sender.dateValue timeIntervalSince1970] * 1000.0);
  long long previous = self.lastMillis;
  self.lastMillis = current;
  osui_fire_date_change(self->handle, (jlong)previous, (jlong)current);
}

@end

// The target for the date picker with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiDatePickerTarget *osui_date_target(jlong handle) {
  if (!g_dateTargets) return NULL;
  OsuiDatePickerTarget *t = g_dateTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiDatePickerTarget class]] ? t : NULL;
}

// Dispatch a date change to the Scala callback registered for `handle`.
static void osui_fire_date_change(jlong handle, jlong oldValue, jlong newValue) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_dateCount; i++) {
    if (g_dates[i].handle == handle) { cb = g_dates[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID dateMethod = NULL;   // DateCallback.onValueChanged(JJ)V
  if (dateMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/DateCallback");
    if (decl) dateMethod = (*je)->GetMethodID(je, decl, "onValueChanged", "(JJ)V");
  }

  if (dateMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, dateMethod, (jlong)oldValue, (jlong)newValue);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// The epoch-millis <-> NSDate conversion (both directions round-trip exactly;
// verified with a standalone probe).
static NSDate *osui_date_from_millis(jlong millis) {
  return [NSDate dateWithTimeIntervalSince1970:(double)millis / 1000.0];
}

static jlong osui_millis_from_date(NSDate *date) {
  if (!date) return 0;
  return (jlong)([date timeIntervalSince1970] * 1000.0);
}

// ---------------------------------------------------------------------------
// Date picker JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nDatePickerCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSDatePicker *picker = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      picker = [[NSDatePicker alloc] initWithFrame:frame];
      OsuiDatePickerTarget *target = [[OsuiDatePickerTarget alloc]
          initWithHandle:(jlong)(intptr_t)picker
                 millis:osui_millis_from_date(picker.dateValue)];
      [picker setTarget:target];
      [picker setAction:@selector(osuiDatePickerAction:)];

      if (!g_dateTargets) g_dateTargets = [[NSMutableDictionary alloc] init];
      g_dateTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)picker]] = target;

      osui_attach_view(parentView, picker);
    }
  });
  return (jlong)(intptr_t)picker;
}

// A programmatic write is silent (AppKit sends no action for it), but the
// remembered instant still has to follow the control or the next user pick would
// report a stale "old". The control holds whatever instant it is given.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jlong millis) {
  (void)thiz;
  osui_store_vm(env);
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return;
  osui_on_main(^{
    picker.dateValue = osui_date_from_millis(millis);
    OsuiDatePickerTarget *target = osui_date_target(handle);
    if (target) target.lastMillis = osui_millis_from_date(picker.dateValue);
  });
}

JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nDatePickerGetValue(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return 0;
  __block jlong v = 0;
  osui_on_main(^{ v = osui_millis_from_date(picker.dateValue); });
  return (jlong)v;
}

// The picker is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  (void)env;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return;
  osui_on_main(^{
    [picker setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nDatePickerIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [picker isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return;
  osui_on_main(^{
    [picker setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nDatePickerIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [picker isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return;
  osui_on_main(^{
    [picker setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (picker) {
    osui_on_main(^{ frame = [picker frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Date picker: Scala date-change callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetValueChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_dateCount; i++) {
    if (g_dates[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_dates[slot].callback) (*env)->DeleteGlobalRef(env, g_dates[slot].callback);
      if (g_dates[slot].cls)      (*env)->DeleteGlobalRef(env, g_dates[slot].cls);
      if (slot != g_dateCount - 1) g_dates[slot] = g_dates[g_dateCount - 1];
      memset(&g_dates[g_dateCount - 1], 0, sizeof(OsuiDateReg));
      g_dateCount--;
    }
  } else {
    if (slot < 0) {
      if (g_dateCount == g_dateCap) {
        int newCap = g_dateCap ? g_dateCap * 2 : 16;
        OsuiDateReg *grown = (OsuiDateReg *)realloc(g_dates,
            (size_t)newCap * sizeof(OsuiDateReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_dates   = grown;
        g_dateCap = newCap;
      }
      slot = g_dateCount++;
      memset(&g_dates[slot], 0, sizeof(OsuiDateReg));
    }
    if (g_dates[slot].callback) (*env)->DeleteGlobalRef(env, g_dates[slot].callback);
    if (g_dates[slot].cls)      (*env)->DeleteGlobalRef(env, g_dates[slot].cls);
    g_dates[slot].handle   = handle;
    g_dates[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_dates[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: pick `millis` as if the user chose it.
//
// This sets the value through the real control and then sends the control's real
// action to its real target — the same method AppKit sends when the user picks
// an instant — so registration and dispatch are genuinely exercised. The whole
// path is synchronous, so the caller observes the event before this function
// returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateDatePickerChange(JNIEnv *env,
    jobject thiz, jlong handle, jlong millis) {
  (void)thiz;
  osui_store_vm(env);
  NSDatePicker *picker = (NSDatePicker *)(intptr_t)handle;
  if (!picker) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiDatePickerTarget *target = osui_date_target(handle);
      if (!target) return;
      picker.dateValue = osui_date_from_millis(millis);
      [target osuiDatePickerAction:picker];
    }
  });
}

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

static void osui_fire_color_change(jlong handle,
    jdouble oR, jdouble oG, jdouble oB, jdouble oA,
    jdouble nR, jdouble nG, jdouble nB, jdouble nA);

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

// Dispatch a colour change to the Scala callback registered for `handle`. Each
// colour is passed as a 4-element jdoubleArray of sRGB components.
static void osui_fire_color_change(jlong handle,
    jdouble oR, jdouble oG, jdouble oB, jdouble oA,
    jdouble nR, jdouble nG, jdouble nB, jdouble nA) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_colorCount; i++) {
    if (g_colors[i].handle == handle) { cb = g_colors[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID colorMethod = NULL;   // ColorCallback.onColorChanged([D[D)V
  if (colorMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/ColorCallback");
    if (decl) colorMethod = (*je)->GetMethodID(je, decl, "onColorChanged", "([D[D)V");
  }

  if (colorMethod != NULL) {
    jdouble oldBuf[4] = {oR, oG, oB, oA};
    jdouble newBuf[4] = {nR, nG, nB, nA};
    jdoubleArray oldArr = (*je)->NewDoubleArray(je, 4);
    jdoubleArray newArr = (*je)->NewDoubleArray(je, 4);
    if (oldArr) (*je)->SetDoubleArrayRegion(je, oldArr, 0, 4, oldBuf);
    if (newArr) (*je)->SetDoubleArrayRegion(je, newArr, 0, 4, newBuf);
    (*je)->CallVoidMethod(je, cb, colorMethod, oldArr, newArr);
    if (oldArr) (*je)->DeleteLocalRef(je, oldArr);
    if (newArr) (*je)->DeleteLocalRef(je, newArr);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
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

static void osui_fire_font_change(jlong handle, NSString *oldFamily, double oldSize,
    NSString *newFamily, double newSize);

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

// Dispatch a font change to the Scala callback registered for `handle`. The
// fonts are passed as family strings and point sizes.
static void osui_fire_font_change(jlong handle, NSString *oldFamily, double oldSize,
    NSString *newFamily, double newSize) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_fontCount; i++) {
    if (g_fonts[i].handle == handle) { cb = g_fonts[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID fontMethod = NULL;   // FontCallback.onFontChanged(Ljava/lang/String;DLjava/lang/String;D)V
  if (fontMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/FontCallback");
    if (decl) fontMethod = (*je)->GetMethodID(je, decl, "onFontChanged",
        "(Ljava/lang/String;DLjava/lang/String;D)V");
  }

  if (fontMethod != NULL) {
    const char *oldUtf = oldFamily ? [oldFamily UTF8String] : "";
    const char *newUtf = newFamily ? [newFamily UTF8String] : "";
    jstring oldStr = (*je)->NewStringUTF(je, oldUtf);
    jstring newStr = (*je)->NewStringUTF(je, newUtf);
    (*je)->CallVoidMethod(je, cb, fontMethod, oldStr, (jdouble)oldSize, newStr, (jdouble)newSize);
    if (oldStr) (*je)->DeleteLocalRef(je, oldStr);
    if (newStr) (*je)->DeleteLocalRef(je, newStr);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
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

// ---------------------------------------------------------------------------
// File chooser (open/save panels)
//
// AppKit has no embedded file-chooser control either: the chooser is the open
// panel, opened on demand. The bridge pairs two objects behind one `jlong`
// handle, the same shape as the font chooser:
//
//   * the visible control — an `NSButton` that shows the picked path (or a
//     "Choose..." placeholder while nothing has been picked) and opens the
//     panel when clicked;
//   * OsuiFileChooserTarget — owns the picked path and fires the Scala callback.
//
// The panel is modal and driven by the user, so a real pick cannot be exercised
// headlessly; `Ui.simulateFileChooserChange` routes a path through the same
// target method the panel's result would, so registration and dispatch are
// genuinely exercised. A programmatic write updates the path silently.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the chooser it
// serves. The button holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

static void osui_fire_file_chosen(jlong handle, NSString *path);

// The button's title: the picked path, or a placeholder while nothing has been
// picked.
static NSString *osui_file_title(NSString *path) {
  return (path && [path length] > 0) ? path : @"Choose...";
}

@interface OsuiFileChooserTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h path:(NSString *)p foldersOnly:(BOOL)folders;

/// The path of the file that was picked; the empty string before anything has.
@property(nonatomic, copy) NSString *path;

/// Whether the panel picks directories instead of files.
@property(nonatomic) BOOL foldersOnly;

/// The button's action: open the panel, and route its result through
/// `osuiHandleChosenPath:`.
- (void)osuiOpenChooser:(id)sender;

/// Route a picked path through the control: remember it, show it, and report it.
- (void)osuiHandleChosenPath:(NSString *)path;
@end

@implementation OsuiFileChooserTarget

- (instancetype)initWithHandle:(jlong)h path:(NSString *)p foldersOnly:(BOOL)folders {
  if (self = [super init]) {
    self->handle = h;
    _path = [p copy];   // `copy` property: retained for the chooser's lifetime
    _foldersOnly = folders;
  }
  return self;
}

- (void)osuiOpenChooser:(id)sender {
  NSOpenPanel *panel = [NSOpenPanel openPanel];   // autoreleased; we do not own it
  [panel setCanChooseFiles:!self.foldersOnly];
  [panel setCanChooseDirectories:self.foldersOnly];
  NSInteger result = [panel runModal];
  if (result == NSModalResponseOK) {
    NSURL *url = [[panel URLs] firstObject];
    if (url) {
      NSString *chosen = [url path];
      if (chosen) [self osuiHandleChosenPath:chosen];
    }
  }
}

- (void)osuiHandleChosenPath:(NSString *)path {
  NSButton *button = (NSButton *)(intptr_t)self->handle;
  [button setTitle:osui_file_title(path)];
  self.path = path;
  osui_fire_file_chosen(self->handle, path);
}

@end

// The target for the file chooser with the given handle, or NULL. Must be
// called on the main thread (the dictionary is main-thread only), which is
// always the case inside an osui_on_main block.
static OsuiFileChooserTarget *osui_file_target(jlong handle) {
  if (!g_fileTargets) return NULL;
  OsuiFileChooserTarget *t = g_fileTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiFileChooserTarget class]] ? t : NULL;
}

// Dispatch a picked path to the Scala callback registered for `handle`.
static void osui_fire_file_chosen(jlong handle, NSString *path) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_fileCount; i++) {
    if (g_files[i].handle == handle) { cb = g_files[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID fileMethod = NULL;   // FileCallback.onFileChosen(Ljava/lang/String;)V
  if (fileMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/FileCallback");
    if (decl) fileMethod = (*je)->GetMethodID(je, decl, "onFileChosen", "(Ljava/lang/String;)V");
  }

  if (fileMethod != NULL) {
    const char *utf = path ? [path UTF8String] : "";
    jstring pathStr = (*je)->NewStringUTF(je, utf);
    (*je)->CallVoidMethod(je, cb, fileMethod, pathStr);
    if (pathStr) (*je)->DeleteLocalRef(je, pathStr);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// File chooser JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFileChooserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSButton *chooser = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      // A fresh chooser holds no file yet, so its button shows the placeholder.
      NSString *path = @"";
      NSButton *button = [[NSButton alloc] initWithFrame:frame];
      [button setTitle:osui_file_title(path)];
      OsuiFileChooserTarget *target = [[OsuiFileChooserTarget alloc]
          initWithHandle:(jlong)(intptr_t)button path:path foldersOnly:NO];
      [button setTarget:target];
      [button setAction:@selector(osuiOpenChooser:)];

      if (!g_fileTargets) g_fileTargets = [[NSMutableDictionary alloc] init];
      g_fileTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)button]] = target;

      osui_attach_view(parentView, button);
      chooser = button;
    }
  });
  return (jlong)(intptr_t)chooser;
}

// The folder chooser: the same control, but its panel picks directories instead
// of files. Everything else (path, enabled, visibility, bounds, the
// file-chosen callback, showChooser) is shared with the file chooser, so only
// creation differs.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFolderChooserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSButton *chooser = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      // A fresh chooser holds no folder yet, so its button shows the placeholder.
      NSString *path = @"";
      NSButton *button = [[NSButton alloc] initWithFrame:frame];
      [button setTitle:osui_file_title(path)];
      OsuiFileChooserTarget *target = [[OsuiFileChooserTarget alloc]
          initWithHandle:(jlong)(intptr_t)button path:path foldersOnly:YES];
      [button setTarget:target];
      [button setAction:@selector(osuiOpenChooser:)];

      if (!g_fileTargets) g_fileTargets = [[NSMutableDictionary alloc] init];
      g_fileTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)button]] = target;

      osui_attach_view(parentView, button);
      chooser = button;
    }
  });
  return (jlong)(intptr_t)chooser;
}

// A programmatic write is silent (the panel is not involved), but the path still
// has to follow the control so a later read — and the next pick's button title —
// reflect it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetPath(JNIEnv *env, jobject thiz,
    jlong handle, jstring path) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsPath = osui_nsstring(env, path, "");
  osui_on_main(^{
    OsuiFileChooserTarget *target = osui_file_target(handle);
    if (!target) return;
    target.path = nsPath;
    NSButton *button = (NSButton *)(intptr_t)handle;
    [button setTitle:osui_file_title(nsPath)];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nFileChooserGetPath(JNIEnv *env,
    jobject thiz, jlong handle) {
  __block NSString *path = @"";
  osui_on_main(^{
    OsuiFileChooserTarget *target = osui_file_target(handle);
    if (target) path = target.path;
  });
  if (!path) path = @"";
  return (*env)->NewStringUTF(env, [path UTF8String]);
}

// The chooser is a button, i.e. an NSControl, so it carries its own enabled
// switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  (void)env;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFileChooserIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [button isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFileChooserIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [button isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserGetBounds(JNIEnv *env,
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
// File chooser: Scala file-chosen callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetFileChosenCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_fileCount; i++) {
    if (g_files[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_files[slot].callback) (*env)->DeleteGlobalRef(env, g_files[slot].callback);
      if (g_files[slot].cls)      (*env)->DeleteGlobalRef(env, g_files[slot].cls);
      if (slot != g_fileCount - 1) g_files[slot] = g_files[g_fileCount - 1];
      memset(&g_files[g_fileCount - 1], 0, sizeof(OsuiFileReg));
      g_fileCount--;
    }
  } else {
    if (slot < 0) {
      if (g_fileCount == g_fileCap) {
        int newCap = g_fileCap ? g_fileCap * 2 : 16;
        OsuiFileReg *grown = (OsuiFileReg *)realloc(g_files,
            (size_t)newCap * sizeof(OsuiFileReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_files   = grown;
        g_fileCap = newCap;
      }
      slot = g_fileCount++;
      memset(&g_files[slot], 0, sizeof(OsuiFileReg));
    }
    if (g_files[slot].callback) (*env)->DeleteGlobalRef(env, g_files[slot].callback);
    if (g_files[slot].cls)      (*env)->DeleteGlobalRef(env, g_files[slot].cls);
    g_files[slot].handle   = handle;
    g_files[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_files[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: pick `path` as if the user chose it.
//
// This routes the path through the same target method the open panel's result
// would, so registration and dispatch are genuinely exercised. The whole path is
// synchronous, so the caller observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateFileChooserChange(JNIEnv *env,
    jobject thiz, jlong handle, jstring path) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsPath = osui_nsstring(env, path, "");
  osui_on_main(^{
    @autoreleasepool {
      OsuiFileChooserTarget *target = osui_file_target(handle);
      if (!target) return;
      [target osuiHandleChosenPath:nsPath];
    }
  });
}

// ---------------------------------------------------------------------------
// File chooser: open the toolkit's file chooser.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserShowChooser(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiFileChooserTarget *target = osui_file_target(handle);
    if (!target) return;
    [target osuiOpenChooser:nil];
  });
}

// ---------------------------------------------------------------------------
// Segmented control (NSSegmentedControl)
//
// A segmented control presents a row of labelled segments of which the user
// picks exactly one. It reports the pick through its target/action mechanism
// exactly like the slider, spin box and switch button — AppKit sends the action
// when the user picks a segment and never for a programmatic
// `setSelectedSegment:` (verified with a standalone probe), so programmatic
// writes are silent by default.
//
// Two AppKit behaviours shape the macOS module (both verified with standalone
// probes):
//
//  1. An out-of-range `setSelectedSegment:` throws NSRangeException and crashes
//     the process, so every write path bounds-checks and ignores an
//     out-of-range index — the behaviour the combo box / list box / radio group
//     already follow.
//  2. Re-picking the already-selected segment re-fires the action (unlike the
//     combo box / list box, whose controls dedupe natively), so the target
//     remembers the selection and only reports a change: a re-pick stays
//     silent, matching every other selection widget's contract.
//
// The segment list is rebuilt by `setSegments:`: the selection is cleared first
// (while the current count is still valid, so resizing can never land on a
// stale selection), the count is resized, the labels are set, and the selection
// stays cleared — a replaced list starts with nothing selected, the same
// contract the list box follows.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the control it
// serves. The control holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

@interface OsuiSegmentedTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;
- (void)fire:(id)sender;

// The segment the control is considered to hold for deduplication: a pick only
// reports an event when it moves the selection away from this. Every write path
// (and every reported event) keeps it in step, so a re-pick stays silent.
@property(nonatomic) NSInteger lastSelected;
@end

@implementation OsuiSegmentedTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    self.lastSelected = -1;   // a fresh control selects nothing
  }
  return self;
}

// AppKit calls this when the user picks a segment.
- (void)fire:(id)sender {
  (void)sender;
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)self->handle;
  if (!seg) return;
  NSInteger current = [seg selectedSegment];
  if (current == self.lastSelected) return;   // re-pick: the selection didn't move
  self.lastSelected = current;
  osui_fire_selection(self->handle, (jint)current);
}

@end

// The target for the segmented control, or NULL. Must be called on the main
// thread (the control is main-thread only), which is always the case inside an
// osui_on_main block.
static OsuiSegmentedTarget *osui_segment_target(NSSegmentedControl *seg) {
  if (!seg) return NULL;
  OsuiSegmentedTarget *t = (OsuiSegmentedTarget *)[seg target];
  return [t isKindOfClass:[OsuiSegmentedTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Segmented control JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSegmentedControlCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSSegmentedControl *seg = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      seg = [[NSSegmentedControl alloc] initWithFrame:frame];

      OsuiSegmentedTarget *target =
          [[OsuiSegmentedTarget alloc] initWithHandle:(jlong)(intptr_t)seg];
      [seg setTarget:target];
      [seg setAction:@selector(fire:)];

      osui_attach_view(parentView, seg);
    }
  });
  return (jlong)(intptr_t)seg;
}

// Replaces the whole segment list and clears the selection: a replaced list must
// start with nothing selected (the same contract the list box follows). The Java
// String[] is converted to an immutable NSArray on this thread (the JNI env
// belongs to it), then handed to the control on the main thread.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetSegments(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray segments) {
  (void)thiz;
  osui_store_vm(env);
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;
  if (!seg) return;

  NSMutableArray *tmp = [NSMutableArray array];
  jsize count = segments ? (*env)->GetArrayLength(env, segments) : 0;
  for (jsize i = 0; i < count; i++) {
    jstring element = (jstring)(*env)->GetObjectArrayElement(env, segments, i);
    [tmp addObject:osui_nsstring(env, element, "")];
    if (element) (*env)->DeleteLocalRef(env, element);
  }
  NSArray *nsSegments = [[NSArray alloc] initWithArray:tmp];   // retained; we own it

  osui_on_main(^{
    @autoreleasepool {
      // Clear the selection first, while the current segment count is still
      // valid, so resizing the count can never land on a stale selection.
      [seg setSelectedSegment:-1];
      [seg setSegmentCount:(NSInteger)nsSegments.count];
      for (NSInteger i = 0; i < (NSInteger)nsSegments.count; i++) {
        [seg setLabel:[nsSegments objectAtIndex:i] forSegment:i];
      }
      OsuiSegmentedTarget *target = osui_segment_target(seg);
      if (target) target.lastSelected = -1;
    }
  });

  [nsSegments release];   // balance the alloc above
}

// Returns the current segments as a java.lang.String[]. The values are read on
// the main thread (AppKit is not thread-safe) one at a time and converted here.
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nSegmentedControlGetSegments(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;

  __block NSInteger count = 0;
  if (seg) {
    osui_on_main(^{ count = [seg segmentCount]; });
  }

  jclass stringClass = (*env)->FindClass(env, "java/lang/String");
  jobjectArray result = (*env)->NewObjectArray(env, (jsize)count, stringClass, NULL);
  for (NSInteger i = 0; i < count; i++) {
    __block NSString *item = nil;
    if (seg) {
      osui_on_main(^{ item = [seg labelForSegment:i]; });
    }
    const char *utf8 = item ? [item UTF8String] : "";
    jstring element = (*env)->NewStringUTF(env, utf8);
    if (result) {
      (*env)->SetObjectArrayElement(env, result, i, element);
    }
    if (element) (*env)->DeleteLocalRef(env, element);
  }
  return result;
}

// The control's `selectedSegment` is authoritative: -1 when nothing is selected.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nSegmentedControlGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;
  if (!seg) return -1;
  __block jint index = -1;
  osui_on_main(^{
    index = (jint)[seg selectedSegment];
  });
  return index;
}

// Selects a segment without firing an event: a programmatic
// `setSelectedSegment:` does not send the action (verified with a standalone
// probe). An out-of-range index is ignored — AppKit throws NSRangeException on
// one, so the bridge bounds-checks — matching the combo box / list box / radio
// group. The remembered selection is kept in step so the next real pick never
// reports a stale "previous".
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;
  if (!seg) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiSegmentedTarget *target = osui_segment_target(seg);
      if (!target) return;
      if (index < 0 || index >= [seg segmentCount]) return;
      [seg setSelectedSegment:index];
      target.lastSelected = index;
    }
  });
}

// The control is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;
  if (!seg) return;
  osui_on_main(^{
    [seg setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSegmentedControlIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;
  if (!seg) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [seg isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;
  if (!seg) return;
  osui_on_main(^{
    [seg setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSegmentedControlIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;
  if (!seg) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [seg isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;
  if (!seg) return;
  osui_on_main(^{
    [seg setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;
  if (seg) {
    osui_on_main(^{ frame = [seg frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Segmented control: Scala selection callback registration
// ---------------------------------------------------------------------------
// Shares the combo box / list box registration table and SelectionCallback
// contract: a segmented control reports the same SelectionChangeEvent, so all
// three route through the same dispatch. At most one registration per native
// handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_selectionCount; i++) {
    if (g_selections[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_selections[slot].callback) (*env)->DeleteGlobalRef(env, g_selections[slot].callback);
      if (g_selections[slot].cls)      (*env)->DeleteGlobalRef(env, g_selections[slot].cls);
      if (slot != g_selectionCount - 1) g_selections[slot] = g_selections[g_selectionCount - 1];
      memset(&g_selections[g_selectionCount - 1], 0, sizeof(OsuiSelectionReg));
      g_selectionCount--;
    }
  } else {
    if (slot < 0) {
      if (g_selectionCount == g_selectionCap) {
        int newCap = g_selectionCap ? g_selectionCap * 2 : 16;
        OsuiSelectionReg *grown = (OsuiSelectionReg *)realloc(g_selections,
            (size_t)newCap * sizeof(OsuiSelectionReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_selections   = grown;
        g_selectionCap = newCap;
      }
      slot = g_selectionCount++;
      memset(&g_selections[slot], 0, sizeof(OsuiSelectionReg));
    }
    if (g_selections[slot].callback) (*env)->DeleteGlobalRef(env, g_selections[slot].callback);
    if (g_selections[slot].cls)      (*env)->DeleteGlobalRef(env, g_selections[slot].cls);
    g_selections[slot].handle   = handle;
    g_selections[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_selections[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: select a segment as if the user picked it.
//
// This moves the control to `index` through the real control and then sends the
// control's real action to its real target — the same method AppKit sends when
// the user picks a segment — so registration and dispatch are genuinely
// exercised. The target's deduplication then reports the change (or stays
// silent for a re-pick), exactly as a real pick would. An out-of-range index is
// ignored (AppKit throws on one). The whole path is synchronous, so the caller
// observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSegmentedControlSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSSegmentedControl *seg = (NSSegmentedControl *)(intptr_t)handle;
  if (!seg) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiSegmentedTarget *target = osui_segment_target(seg);
      if (!target) return;
      if (index < 0 || index >= [seg segmentCount]) return;
      [seg setSelectedSegment:index];
      [target fire:seg];
    }
  });
}

// ---------------------------------------------------------------------------
// Rating / star control (composite: a row of star buttons)
//
// AppKit has no dedicated rating control, so the bridge builds one from a row
// of star buttons inside a container view: the container is the widget on
// screen (geometry and visibility apply to it), and each star is an NSButton
// that reports its own click through the target/action mechanism. The target
// below owns the stars and the remembered rating, fires the Scala callback when
// the user rates, and redraws the stars to reflect the rating.
//
// Three behaviours shape the macOS module (the first two verified with a
// standalone probe):
//
//  1. The container is a plain NSView, which has no native disabled state, so
//     the user's enabled intent is applied to every star and remembered on the
//     target (the same trick the progress bar uses for its switch).
//  2. A star's click is identified by the star's `tag` (its 0-based index), so
//     one action method serves every star.
//  3. Re-rating the same value reports nothing: the target remembers the rating
//     and only reports a change, matching every other stateful widget's "a
//     programmatic write / re-pick stays silent" contract.
//
// The rating is carried as an Int (0 = unrated, 1..maxRating = that many stars
// lit); an out-of-range write is clamped into 0..maxRating.
//
// Lifetime: the target and the stars are created with alloc/init and
// deliberately never released (this module is compiled without ARC), so they
// outlive the container they serve. The container holds its subviews and the
// stars hold their target as weak `assign` references, so the never-released
// target is what keeps them alive.
// ---------------------------------------------------------------------------

static void osui_fire_rating(jlong handle, jint rating);

@interface OsuiRatingTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h maxRating:(NSInteger)m;
- (void)starClicked:(id)sender;
- (void)osuiRedraw;

/// The number of stars the control displays; fixed at creation.
@property(nonatomic) NSInteger maxRating;
/// The rating the control currently holds; a click reports it and a
/// programmatic write keeps it in step.
@property(nonatomic) NSInteger rating;
/// The user's enabled intent; the container (a plain NSView) has no native
/// disabled state of its own, so it is applied to every star and remembered.
@property(nonatomic) BOOL enabled;
/// The star buttons, in order; the target redraws them to reflect the rating.
@property(nonatomic, retain) NSMutableArray<NSButton *> *stars;
@end

@implementation OsuiRatingTarget

- (instancetype)initWithHandle:(jlong)h maxRating:(NSInteger)m {
  if (self = [super init]) {
    self->handle = h;
    self.maxRating = m;
    self.rating = 0;          // a fresh control is unrated
    self.enabled = YES;
    _stars = [[NSMutableArray alloc] init];
  }
  return self;
}

// AppKit calls this when the user clicks a star. The star's tag is its 0-based
// index, so the rating is the tag + 1. A re-rating of the same value reports
// nothing: the remembered rating only moves when the rating actually changes.
- (void)starClicked:(id)sender {
  NSButton *star = (NSButton *)sender;
  if (![star isKindOfClass:[NSButton class]]) return;
  NSInteger newRating = [star tag] + 1;
  if (newRating < 0) newRating = 0;
  if (newRating > self.maxRating) newRating = self.maxRating;
  if (newRating == self.rating) return;   // re-rating: the rating didn't move
  self.rating = newRating;
  [self osuiRedraw];
  osui_fire_rating(self->handle, (jint)newRating);
}

// Paints the stars: the first `rating` stars are lit, the rest are not.
- (void)osuiRedraw {
  for (NSButton *star in self.stars) {
    [star setTitle:([star tag] < self.rating) ? @"\u2605" : @"\u2606"];
  }
}

@end

// The target for the rating control with the given handle, or NULL. Must be
// called on the main thread (the dictionary is main-thread only), which is
// always the case inside an osui_on_main block.
static OsuiRatingTarget *osui_rating_target(jlong handle) {
  if (!g_ratingTargets) return NULL;
  OsuiRatingTarget *t = g_ratingTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiRatingTarget class]] ? t : NULL;
}

// Dispatch a rating to the Scala callback registered for `handle`.
static void osui_fire_rating(jlong handle, jint rating) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_ratingCount; i++) {
    if (g_ratings[i].handle == handle) { cb = g_ratings[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID ratingMethod = NULL;   // RatingCallback.onRatingChanged(I)V
  if (ratingMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/RatingCallback");
    if (decl) ratingMethod = (*je)->GetMethodID(je, decl, "onRatingChanged", "(I)V");
  }

  if (ratingMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, ratingMethod, (jint)rating);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Rating control JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nRatingControlCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h, jint maxRating) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSView *container = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      container = [[NSView alloc] initWithFrame:frame];

      OsuiRatingTarget *target =
          [[OsuiRatingTarget alloc] initWithHandle:(jlong)(intptr_t)container
                                         maxRating:maxRating];

      // One star button per unit of rating, laid out left to right and
      // vertically centred. Each star's tag is its 0-based index, so one action
      // method serves every star. A fresh control is unrated, so every star
      // starts unlit.
      CGFloat starWidth = 24, starHeight = 20, gap = 4;
      CGFloat y0 = (frame.size.height - starHeight) / 2.0;
      for (NSInteger i = 0; i < maxRating; i++) {
        NSButton *star = [[NSButton alloc]
            initWithFrame:NSMakeRect(i * (starWidth + gap), y0, starWidth, starHeight)];
        [star setTitle:@"\u2606"];
        [star setButtonType:NSButtonTypeMomentaryChange];
        [star setBordered:NO];
        [star setTag:i];
        [star setTarget:target];
        [star setAction:@selector(starClicked:)];
        [container addSubview:star];
        [target.stars addObject:star];
      }

      if (!g_ratingTargets) g_ratingTargets = [[NSMutableDictionary alloc] init];
      g_ratingTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)container]] = target;

      osui_attach_view(parentView, container);
    }
  });
  return (jlong)(intptr_t)container;
}

// The rating the control currently holds: 0 = unrated, 1..maxRating = that
// many stars lit. Read straight off the target (which remembers it).
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nRatingControlGetRating(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block jint rating = 0;
  osui_on_main(^{
    OsuiRatingTarget *target = osui_rating_target(handle);
    if (target) rating = (jint)target.rating;
  });
  return rating;
}

// Sets the rating without firing an event: the target only reports a change
// when the user rates, so a programmatic write stays silent. An out-of-range
// rating is clamped into 0..maxRating (the behaviour every OS toolkit gives a
// rating control). The stars are redrawn to reflect the new rating.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetRating(JNIEnv *env, jobject thiz,
    jlong handle, jint rating) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiRatingTarget *target = osui_rating_target(handle);
      if (!target) return;
      NSInteger clamped = rating;
      if (clamped < 0) clamped = 0;
      if (clamped > target.maxRating) clamped = target.maxRating;
      target.rating = clamped;
      [target osuiRedraw];
    }
  });
}

// The container is a plain NSView, which has no native disabled state, so the
// user's enabled intent is applied to every star and remembered on the target
// (the same trick the progress bar uses for its switch).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiRatingTarget *target = osui_rating_target(handle);
      if (!target) return;
      target.enabled = (BOOL)enabled;
      for (NSButton *star in target.stars) {
        [star setEnabled:(BOOL)enabled];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRatingControlIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiRatingTarget *target = osui_rating_target(handle);
    if (target) e = target.enabled;
  });
  return (jboolean)e;
}

// Visibility and geometry apply to the container: it is the widget on screen,
// so hiding or moving it hides or moves the whole row of stars.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSView *container = (NSView *)(intptr_t)handle;
  if (!container) return;
  osui_on_main(^{
    [container setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRatingControlIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSView *container = (NSView *)(intptr_t)handle;
  if (!container) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [container isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSView *container = (NSView *)(intptr_t)handle;
  if (!container) return;
  osui_on_main(^{
    [container setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSView *container = (NSView *)(intptr_t)handle;
  if (container) {
    osui_on_main(^{ frame = [container frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Rating control: Scala rating callback registration
// ---------------------------------------------------------------------------
// Owns its own registration table and RatingCallback contract: a rating is
// neither a toggle nor a selection, so it routes through its own dispatch. At
// most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetRatingChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_ratingCount; i++) {
    if (g_ratings[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_ratings[slot].callback) (*env)->DeleteGlobalRef(env, g_ratings[slot].callback);
      if (g_ratings[slot].cls)      (*env)->DeleteGlobalRef(env, g_ratings[slot].cls);
      if (slot != g_ratingCount - 1) g_ratings[slot] = g_ratings[g_ratingCount - 1];
      memset(&g_ratings[g_ratingCount - 1], 0, sizeof(OsuiRatingReg));
      g_ratingCount--;
    }
  } else {
    if (slot < 0) {
      if (g_ratingCount == g_ratingCap) {
        int newCap = g_ratingCap ? g_ratingCap * 2 : 16;
        OsuiRatingReg *grown = (OsuiRatingReg *)realloc(g_ratings,
            (size_t)newCap * sizeof(OsuiRatingReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_ratings   = grown;
        g_ratingCap = newCap;
      }
      slot = g_ratingCount++;
      memset(&g_ratings[slot], 0, sizeof(OsuiRatingReg));
    }
    if (g_ratings[slot].callback) (*env)->DeleteGlobalRef(env, g_ratings[slot].callback);
    if (g_ratings[slot].cls)      (*env)->DeleteGlobalRef(env, g_ratings[slot].cls);
    g_ratings[slot].handle   = handle;
    g_ratings[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_ratings[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: rate `rating` stars as if the user clicked that star.
//
// This sends the star's real action to its real target — the same method
// AppKit sends when the user clicks a star — so registration and dispatch are
// genuinely exercised. The target's deduplication then reports the change (or
// stays silent for a re-rating), exactly as a real click would. A rating below
// 1 is raised to 1 and one above maxRating is lowered, since a user pick always
// lights at least one star. The whole path is synchronous, so the caller
// observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateRatingControlChange(JNIEnv *env, jobject thiz,
    jlong handle, jint rating) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiRatingTarget *target = osui_rating_target(handle);
      if (!target) return;
      if ([target.stars count] == 0) return;
      // A user pick always lights at least one star; clamp the simulated
      // rating into 1..maxRating.
      NSInteger r = rating;
      if (r < 1) r = 1;
      if (r > target.maxRating) r = target.maxRating;
      NSButton *star = [target.stars objectAtIndex:(NSUInteger)(r - 1)];
      [target starClicked:star];
    }
  });
}

// ---------------------------------------------------------------------------
// Search field (NSSearchField)
//
// A search field is a text field whose distinctive behaviour is the submit: the
// user types a query and submits it (presses Return). It is still an ordinary
// NSControl (an NSSearchField, an NSTextField subclass), so the text field
// machinery applies unchanged for the text change: the same
// NSControlTextDidChangeNotification observation and the same OsuiTextTarget
// observer. On top of that, the search field's action target reports the
// submit: AppKit sends its action when the user presses Return, and the target
// fires the Scala action callback — the same ActionCallback contract and
// dispatch the button uses.
//
// The target below therefore plays two roles: it is the text-change observer
// (inherited from OsuiTextTarget) AND the control's action target (its fire:
// method). Both route through their own established dispatch, keyed by this
// field's native handle, so events cannot cross between fields.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiTextTarget), so it outlives the
// field it observes.
// ---------------------------------------------------------------------------

@interface OsuiSearchTarget : OsuiTextTarget
-(void)fire:(id)sender;
@end

@implementation OsuiSearchTarget

// AppKit calls this when the user submits the search (presses Return). It fires
// the Scala action callback registered for this field — the same dispatch the
// button's click uses.
-(void)fire:(id)sender {
  (void)sender;
  osui_fire_click(self->handle);
}

@end

// ---------------------------------------------------------------------------
// Search field JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSearchFieldCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSSearchField *field = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      field = [[NSSearchField alloc] initWithFrame:frame];
      // A search field starts empty.
      [field setStringValue:@""];

      OsuiSearchTarget *target = [[OsuiSearchTarget alloc]
          initWithHandle:(jlong)(intptr_t)field value:@""];
      // Observe typing in this control so Scala sees the text change.
      [[NSNotificationCenter defaultCenter]
          addObserver:target
             selector:@selector(controlTextDidChange:)
                 name:NSControlTextDidChangeNotification
               object:field];
      // The search field's action fires when the user submits (presses Return).
      [field setTarget:target];
      [field setAction:@selector(fire:)];

      if (!g_textTargets) g_textTargets = [[NSMutableDictionary alloc] init];
      g_textTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)field]] = target;

      osui_attach_view(parentView, field);
    }
  });
  return (jlong)(intptr_t)field;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [field setStringValue:nsText];
    // A programmatic write is not a user edit, but the remembered value still
    // has to follow the control or the next edit would report a stale "old".
    OsuiTextTarget *t = g_textTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)field]];
    if ([t isKindOfClass:[OsuiTextTarget class]]) {
      [(OsuiTextTarget *)t setLastValue:nsText];
    }
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nSearchFieldGetText(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (field) {
    osui_on_main(^{ t = [field stringValue]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle, jstring placeholder) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  NSString *nsText = osui_nsstring(env, placeholder, "");
  osui_on_main(^{
    [field setPlaceholderString:nsText];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nSearchFieldGetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  __block NSString *t = @"";
  if (field) {
    osui_on_main(^{ t = [field placeholderString]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetEditable(JNIEnv *env,
    jobject thiz, jlong handle, jboolean editable) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setEditable:(BOOL)editable];
    [field setSelectable:(BOOL)editable];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSearchFieldIsEditable(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL e = NO;
  osui_on_main(^{ e = [field isEditable]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSearchFieldIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [field isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSearchFieldIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [field isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (!field) return;
  osui_on_main(^{
    [field setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSSearchField *field = (NSSearchField *)(intptr_t)handle;
  if (field) {
    osui_on_main(^{ frame = [field frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Search field: Scala text-change callback registration
// ---------------------------------------------------------------------------
// Shares the text field's registration table and TextChangeCallback contract: a
// search field reports the same ValueChangeEvent, so both route through the same
// dispatch. At most one registration per native handle; a NULL callback removes
// it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetTextChangeCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_textCount; i++) {
    if (g_texts[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
      if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
      if (slot != g_textCount - 1) g_texts[slot] = g_texts[g_textCount - 1];
      memset(&g_texts[g_textCount - 1], 0, sizeof(OsuiTextReg));
      g_textCount--;
    }
  } else {
    if (slot < 0) {
      if (g_textCount == g_textCap) {
        int newCap = g_textCap ? g_textCap * 2 : 16;
        OsuiTextReg *grown = (OsuiTextReg *)realloc(g_texts,
            (size_t)newCap * sizeof(OsuiTextReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_texts   = grown;
        g_textCap = newCap;
      }
      slot = g_textCount++;
      memset(&g_texts[slot], 0, sizeof(OsuiTextReg));
    }
    if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
    if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
    g_texts[slot].handle   = handle;
    g_texts[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_texts[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: replace the field's contents and report it as a user edit.
//
// Typing into a field requires a live event loop and a keyboard focus, which
// the synchronous JNI tests do not have. This drives the same Scala callback
// the real typing path reaches, with the same old/new values, so the
// registration and dispatch logic is genuinely exercised.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSearchFieldEdit(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  NSView *view = (NSView *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      NSSearchField *field = (NSSearchField *)view;
      if (!field) return;
      OsuiTextTarget *target = g_textTargets[[NSNumber numberWithLongLong:handle]];
      // The `lastValue` setter below releases the value it replaces, so
      // `previous` must not be a bare pointer to the ivar: keep a reference
      // that survives for the duration of the fire (the same rule the typing
      // observers follow), or `previous` dangles and
      // osui_fire_text_change would message freed memory.
      NSString *previous = (target && target.lastValue)
          ? [[target.lastValue copy] autorelease] : @"";
      [field setStringValue:nsText];
      if (target) target.lastValue = nsText;
      osui_fire_text_change((jlong)(intptr_t)field, previous, nsText);
    }
  });
}

// ---------------------------------------------------------------------------
// Test helper: submit the field as if the user pressed Return.
//
// This sends the field's real action to its real target — the same method
// AppKit sends when the user submits — so the registration and dispatch are
// genuinely exercised. The whole path is synchronous, so the caller observes
// the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSearchFieldSearch(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      NSSearchField *field = (NSSearchField *)(intptr_t)handle;
      if (!field) return;
      OsuiSearchTarget *target =
          (OsuiSearchTarget *)g_textTargets[[NSNumber numberWithLongLong:handle]];
      if (![target isKindOfClass:[OsuiSearchTarget class]]) return;
      [target fire:field];
    }
  });
}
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
      box = [[NSBox alloc] initWithFrame:frame];
      // A plain panel: a box without a titled border.
      [box setBoxType:NSBoxSecondary];

      OsuiBoxTarget *target =
          [[OsuiBoxTarget alloc] initWithHandle:(jlong)(intptr_t)box];
      if (!g_boxTargets) g_boxTargets = [[NSMutableDictionary alloc] init];
      g_boxTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)box]] = target;

      osui_attach_view(parentView, box);
    }
  });
  return (jlong)(intptr_t)box;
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

// ---------------------------------------------------------------------------
// Stack / card layout target
//
// The NSStackView is an NSView, not an NSControl, so it has no native disabled
// state of its own. The user's enabled intent is therefore remembered on this
// target and round-tripped (the same trick the panel and progress bar use for
// their switches). The selected card index is remembered here too, because
// AppKit exposes no selection accessor on a stack view.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the stack it
// serves.
// ---------------------------------------------------------------------------

@interface OsuiStackTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The user's enabled intent; the stack has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;
/// The index of the card currently shown, or -1 when no card is shown.
@property(nonatomic) NSInteger selectedIndex;
@end

@implementation OsuiStackTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _userEnabled = YES;
    _selectedIndex = -1;
  }
  return self;
}

@end

// The target for the stack with the given handle, or NULL. Must be called on
// the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiStackTarget *osui_stack_target(jlong handle) {
  if (!g_stackTargets) return NULL;
  OsuiStackTarget *t = g_stackTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiStackTarget class]] ? t : NULL;
}

// Show the card at `index` and hide every other card. An index of -1 (or one
// outside the card range) hides every card. Must be called on the main thread.
static void osui_stack_apply(NSStackView *stack, OsuiStackTarget *target) {
  if (!stack) return;
  NSInteger selected = target ? target.selectedIndex : -1;
  NSArray<NSView *> *cards = [stack arrangedSubviews];
  for (NSInteger i = 0; i < (NSInteger)cards.count; i++) {
    [cards[i] setHidden:(i != selected)];
  }
}

// The key a card's fill constraints are stored under on the card itself.
static const void *kOsuiStackCardFill = &kOsuiStackCardFill;

// Constrain `card` so it exactly fills `stack`. NSStackView is an Auto Layout
// container and ignores a card's frame, so without these constraints a plain
// NSBox card collapses to its (tiny) intrinsic content size and switching cards
// has no visible effect. NSLayoutConstraint holds its items with `assign` (not
// retain), so storing the constraints on the card creates no retain cycle. The
// constraints are stored on the card so they can be released on removal. Must
// be called on the main thread.
static void osui_stack_card_fill(NSStackView *stack, NSView *card) {
  [card setTranslatesAutoresizingMaskIntoConstraints:NO];
  NSLayoutConstraint *width = [NSLayoutConstraint
      constraintWithItem:card attribute:NSLayoutAttributeWidth
              relatedBy:NSLayoutRelationEqual
                 toItem:stack attribute:NSLayoutAttributeWidth
              multiplier:1.0 constant:0];
  NSLayoutConstraint *height = [NSLayoutConstraint
      constraintWithItem:card attribute:NSLayoutAttributeHeight
              relatedBy:NSLayoutRelationEqual
                 toItem:stack attribute:NSLayoutAttributeHeight
              multiplier:1.0 constant:0];
  width.active = YES;
  height.active = YES;
  objc_setAssociatedObject(card, kOsuiStackCardFill, @[width, height],
                           OBJC_ASSOCIATION_RETAIN_NONATOMIC);
}

// Deactivate and forget the fill constraints stored on `card` (added by
// osui_stack_card_fill). Must be called on the main thread.
static void osui_stack_card_release(NSView *card) {
  NSArray<NSLayoutConstraint *> *constraints =
      objc_getAssociatedObject(card, kOsuiStackCardFill);
  for (NSLayoutConstraint *constraint in constraints) {
    constraint.active = NO;
  }
  objc_setAssociatedObject(card, kOsuiStackCardFill, nil,
                           OBJC_ASSOCIATION_RETAIN_NONATOMIC);
}

// Parent `view` into `stack` as a hidden card. A no-op if the view is already
// an arranged card of the stack. Must be called on the main thread.
static void osui_stack_add_card(NSStackView *stack, NSView *view) {
  if (!stack || !view) return;
  if ([stack.arrangedSubviews indexOfObject:view] != NSNotFound) return;
  // Detach the view from any previous parent so the stack can adopt it.
  [view removeFromSuperview];
  [stack addArrangedSubview:view];
  // The stack view ignores the card's frame, so give it explicit width/height
  // constraints so it fills the stack (otherwise it collapses to its intrinsic
  // size and switching cards is invisible).
  osui_stack_card_fill(stack, view);
  // A card starts hidden until the stack selects it.
  [view setHidden:YES];
}

// ---------------------------------------------------------------------------
// Stack (NSStackView card container)
//
// A stack is a container that shows exactly one of its children (a card) at a
// time. It is an NSStackView placed inside a window (or another container) that
// adopts child widgets as arranged subviews, of which exactly one is shown. It
// fires no events of its own — switching a card is a layout action, not a user
// gesture the stack reports. The handle is the NSStackView.
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nStackCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSStackView *stack = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      stack = [[NSStackView alloc] initWithFrame:frame];
      [stack setOrientation:NSUserInterfaceLayoutOrientationVertical];
      // A card stack shows one card at a time: no spacing and no insets, so the
      // shown card fills the stack.
      [stack setSpacing:0];
      [stack setEdgeInsets:NSEdgeInsetsMake(0, 0, 0, 0)];

      OsuiStackTarget *target =
          [[OsuiStackTarget alloc] initWithHandle:(jlong)(intptr_t)stack];
      if (!g_stackTargets) g_stackTargets = [[NSMutableDictionary alloc] init];
      g_stackTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)stack]] = target;

      osui_attach_view(parentView, stack);
    }
  });
  return (jlong)(intptr_t)stack;
}

// Parent `card` into the stack as a hidden card. Idempotent: a card that is
// already an arranged card of the stack is left alone.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackAddCard(JNIEnv *env, jobject thiz,
    jlong handle, jlong card) {
  (void)env;
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)card;
  if (!stack || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      osui_stack_add_card(stack, view);
    }
  });
}

// Detach `card` from the stack and re-sync the remembered selection: removing
// the shown card leaves no card shown, and removing a card before the shown one
// shifts the shown index down by one.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackRemoveCard(JNIEnv *env, jobject thiz,
    jlong handle, jlong card) {
  (void)env;
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)card;
  if (!stack || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      NSArray<NSView *> *cards = [stack arrangedSubviews];
      NSInteger idx = [cards indexOfObject:view];
      if (idx == NSNotFound) return;   // not a card of this stack
      OsuiStackTarget *target = osui_stack_target(handle);
      [stack removeArrangedSubview:view];
      osui_stack_card_release(view);   // drop the fill constraints
      [view removeFromSuperview];
      if (target) {
        if (target.selectedIndex == idx) {
          target.selectedIndex = -1;          // the shown card is gone
        } else if (target.selectedIndex > idx) {
          target.selectedIndex -= 1;          // the shown card shifted down
        }
        osui_stack_apply(stack, target);
      }
    }
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nStackGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block jint idx = -1;
  osui_on_main(^{
    OsuiStackTarget *target = osui_stack_target(handle);
    idx = target ? (jint)target.selectedIndex : -1;
  });
  return idx;
}

// An out-of-range index is ignored, leaving the selection untouched.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetSelectedIndex(JNIEnv *env, jobject thiz,
    jlong handle, jint index) {
  (void)env;
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  if (!stack) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiStackTarget *target = osui_stack_target(handle);
      if (!target) return;
      NSInteger count = (NSInteger)[stack.arrangedSubviews count];
      if (index < 0 || index >= count) return;   // out of range: ignore
      target.selectedIndex = index;
      osui_stack_apply(stack, target);
    }
  });
}

// The stack has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the target.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiStackTarget *target = osui_stack_target(handle);
    if (target) target.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nStackIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiStackTarget *target = osui_stack_target(handle);
    e = target ? target.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  if (!stack) return;
  osui_on_main(^{
    [stack setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nStackIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  if (!stack) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [stack isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  if (!stack) return;
  osui_on_main(^{
    [stack setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  if (stack) {
    osui_on_main(^{ frame = [stack frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Flow layout view
//
// A flow lays its children out in rows, wrapping a child that no longer fits
// the container's width onto a new row beneath it. AppKit has no built-in flow
// layout view, so the bridge provides one as a custom NSView subclass that
// positions its subviews itself. Every child keeps its own size — the flow only
// positions the children, it never resizes them. The flow is an NSView, not an
// NSControl, so it has no native disabled state: the user's enabled intent is
// remembered on the view and round-tripped (the trick the panel and stack use
// for their switches).
//
// Layout runs wherever the geometry can change, so it is deterministic with
// and without an event loop: the `addSubview:` override (a child created with
// this view as its parent is laid out immediately) and the mutating JNI calls
// below (add / remove / bounds / spacing), which a test JVM without an event
// loop relies on. The layout is idempotent, so the passes can overlap harmlessly.
//
// Coordinates: AppKit's origin is the bottom-left and y grows upwards, so rows
// are placed from the top edge downwards. A row's children are top-aligned
// within it, and a row is as tall as its tallest child.
// ---------------------------------------------------------------------------

@interface OsuiFlowView : NSView

/// The gap (in points) between two flowed children, on both axes.
@property(nonatomic) NSInteger spacing;
/// The user's enabled intent; the view has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;

@end

// Position the flow's children in rows, wrapping at the container's width. Must
// be called on the main thread.
static void osui_flow_apply(OsuiFlowView *flow) {
  if (!flow) return;
  NSArray<NSView *> *kids = [flow subviews];
  CGFloat width = NSWidth([flow bounds]);
  CGFloat x = 0;                        // cursor along the current row
  CGFloat y = NSHeight([flow bounds]);  // top edge of the current row
  CGFloat rowMaxH = 0;                  // tallest child in the current row
  for (NSView *kid in kids) {
    NSRect f = [kid frame];
    CGFloat cw = f.size.width;
    CGFloat ch = f.size.height;
    if (x > 0 && (x + cw) > width) {
      // The child no longer fits: start a new row beneath this one.
      x = 0;
      y = y - (rowMaxH + (CGFloat)flow.spacing);
      rowMaxH = 0;
    }
    [kid setFrame:NSMakeRect(x, y - ch, cw, ch)];
    x = x + cw + (CGFloat)flow.spacing;
    if (ch > rowMaxH) rowMaxH = ch;
  }
}

@implementation OsuiFlowView

// A child added to the flow is laid out immediately, whether it arrived through
// osui_attach_view (created with this view as its parent) or through re-parenting.
- (void)addSubview:(NSView *)view {
  [super addSubview:view];
  osui_flow_apply(self);
}

@end

// ---------------------------------------------------------------------------
// Flow (flow layout container)
//
// A flow is a container that lays its children out in rows, wrapping at the
// container's width. The handle is the OsuiFlowView. It fires no events of its
// own — laying children out is a layout action, not a user gesture the flow
// reports.
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFlowCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiFlowView *flow = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      flow = [[OsuiFlowView alloc] initWithFrame:frame];
      flow.spacing = 0;
      flow.userEnabled = YES;
      osui_attach_view(parentView, flow);
    }
  });
  return (jlong)(intptr_t)flow;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetSpacing(JNIEnv *env, jobject thiz,
    jlong handle, jint spacing) {
  (void)env;
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (!flow) return;
  osui_on_main(^{
    flow.spacing = (NSInteger)spacing;
    osui_flow_apply(flow);   // a new gap changes the wrap point: re-lay out
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nFlowGetSpacing(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  __block jint s = 0;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (flow) {
    osui_on_main(^{ s = (jint)flow.spacing; });
  }
  return s;
}

// The view has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the view.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (!flow) return;
  osui_on_main(^{
    flow.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFlowIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  osui_on_main(^{
    e = flow ? flow.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (!flow) return;
  osui_on_main(^{
    [flow setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFlowIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (!flow) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [flow isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (!flow) return;
  osui_on_main(^{
    [flow setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
    osui_flow_apply(flow);   // a resize changes the wrap point: re-lay out
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  if (flow) {
    osui_on_main(^{ frame = [flow frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// Parent `child` into the flow; the `addSubview:` override re-lays it out. A
// no-op if the view is already a child of the flow.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!flow || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([flow.subviews indexOfObject:view] != NSNotFound) return;   // already a child
      // Detach the view from any previous parent so the flow can adopt it.
      [view removeFromSuperview];
      [flow addSubview:view];
    }
  });
}

// Detach `child` from the flow and re-lay out the remaining children.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  OsuiFlowView *flow = (OsuiFlowView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!flow || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([flow.subviews indexOfObject:view] == NSNotFound) return;   // not a child
      [view removeFromSuperview];
      osui_flow_apply(flow);   // removeFromSuperview fires no hook: re-lay out
    }
  });
}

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
