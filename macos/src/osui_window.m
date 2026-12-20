// Window, application lifecycle and event pump — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"
#import <Carbon/Carbon.h>

// AppKit window subclass.
//
// `NSWindow.canBecomeKeyWindow` is not part of the public AppKit header, so
// the focusable flag is modelled by overriding the delegate-facing hook and
// exposing it as a property we control. Subclassing is the supported way to
// change when a window accepts focus: NSWindow asks `canBecomeKeyWindow` on
// the window itself, and for a titled window the default is YES only when it
// is a normal window.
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
// The window's content view doubles as the IDE surface drop target
//
// The window registers the custom surface-drag type on its content view; a drop
// of that type reads the payload's text off the drag pasteboard and fires the
// window's drop callback (osui_fire_window_drop). The type is separate from
// the string type a mouse component registers for, so the two drop paths
// never interfere.
// ---------------------------------------------------------------------------
@interface OsuiDropView : NSView <NSDraggingDestination>
/// The window the drop belongs to; the fire dispatcher keys on it.
@property (nonatomic) jlong windowHandle;
@end

@implementation OsuiDropView

// Accept any drop of a registered type.
- (NSDragOperation)draggingEntered:(id<NSDraggingInfo>)sender {
  return NSDragOperationCopy | NSDragOperationMove;
}

// ... and confirm the drop is allowed to proceed.
- (BOOL)prepareForDragOperation:(id<NSDraggingInfo>)sender {
  return YES;
}

// Report the drop: read the payload's text off the drag pasteboard and fire
// the window's drop callback. The real path (a user drop) and the simulate
// path (a stand-in driving this same handler) both land here.
- (BOOL)performDragOperation:(id<NSDraggingInfo>)sender {
  NSString *data =
      [[sender draggingPasteboard] stringForType:osui_surface_drag_type()];
  NSPoint point = [self convertPoint:[sender draggingLocation] fromView:nil];
  osui_fire_window_drop(self.windowHandle, data ?: @"", (jint)point.x, (jint)point.y);
  return YES;
}

@end

// ---------------------------------------------------------------------------
// Application lifecycle
// ---------------------------------------------------------------------------
@interface OsuiApplicationDelegate : NSObject <NSApplicationDelegate>
@end

@implementation OsuiApplicationDelegate
- (void)handleQuitAppleEvent:(NSAppleEventDescriptor *)event
             withReplyEvent:(NSAppleEventDescriptor *)replyEvent {
  (void)event;
  (void)replyEvent;
  // The Dock delivers Quit as the kAEQuitApplication Apple event. A custom
  // event pump does not service NSApplication's normal termination flow, so
  // stop the custom pump only. AIDE's main method then saves the session and
  // shuts down plugins before the process exits.
  g_loopRunning = 0;
}

- (NSApplicationTerminateReply)applicationShouldTerminate:(NSApplication *)sender {
  (void)sender;
  // Ask the polling pump to return so Aide.main can save the session and
  // unload plugins. Cancel AppKit's process-level termination request until
  // that orderly shutdown has run.
  g_loopRunning = 0;
  return NSTerminateCancel;
}
@end

static OsuiApplicationDelegate *g_appDelegate = nil;

JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nAppStart(JNIEnv *env, jobject thiz) {
  (void)thiz;
  osui_store_vm(env);
  __block NSApplication *app = nil;
  osui_on_main(^{
    @autoreleasepool {
      app = [NSApplication sharedApplication];
      [app setActivationPolicy:NSApplicationActivationPolicyRegular];
      if (g_appDelegate == nil) g_appDelegate = [[OsuiApplicationDelegate alloc] init];
      [app setDelegate:g_appDelegate];
      [[NSAppleEventManager sharedAppleEventManager]
          setEventHandler:g_appDelegate
              andSelector:@selector(handleQuitAppleEvent:withReplyEvent:)
            forEventClass:kCoreEventClass
               andEventID:kAEQuitApplication];
    }
  });
  return (jlong)(intptr_t)app;
}

// Set the application icon from the encoded image bytes (e.g. PNG). AppKit
// keeps the image in the dock tile, the window icon and the menu bar, so this
// is the one place the app's identity is set. An empty array clears the icon.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAppSetIcon(JNIEnv *env, jobject thiz,
    jbyteArray bytes) {
  (void)thiz;
  osui_store_vm(env);
  jsize len = bytes ? (*env)->GetArrayLength(env, bytes) : 0;
  NSData *data = nil;
  if (len > 0) {
    jbyte *buf = (*env)->GetByteArrayElements(env, bytes, NULL);
    if (buf) {
      data = [NSData dataWithBytes:(const void *)buf length:(NSUInteger)len];
      (*env)->ReleaseByteArrayElements(env, bytes, buf, JNI_ABORT);
    }
  }
  osui_on_main(^{
    @autoreleasepool {
      NSApplication *app = [NSApplication sharedApplication];
      if (data && [data length] > 0) {
        NSImage *image = [[NSImage alloc] initWithData:data];
        [app setApplicationIconImage:image];
        [image release];
      } else {
        [app setApplicationIconImage:nil];
      }
    }
  });
}

// ---------------------------------------------------------------------------
// Event pump
//
// A timed polling loop rather than `[NSApp run]`: it drains the event queue
// while `g_loopRunning` is set, and it can be entered from whichever thread
// the bootstrap decided is appropriate.
//
// It also honours the Cmd-Q convention: a manual pump has no `[NSApp run]`
// to service the standard application-menu Quit item (which AppKit wires to
// `terminate:`), so Cmd-Q is recognised here and unwinds the pump instead of
// being dispatched — every example quits on Cmd-Q, with or without a menu
// bar. `charactersIgnoringModifiers` strips the modifiers the same way a key
// equivalent does, so the match is on the "q" key plus the Command flag.
// ---------------------------------------------------------------------------

// YES when `evt` is the Cmd-Q key-down that quits the application.
static BOOL osui_is_quit_shortcut(NSEvent *evt) {
  if ([evt type] != NSEventTypeKeyDown) return NO;
  if (([evt modifierFlags] & NSEventModifierFlagCommand) == 0) return NO;
  return [[evt charactersIgnoringModifiers].lowercaseString
            isEqualToString:@"q"];
}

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
        if (osui_is_quit_shortcut(evt)) {
          g_loopRunning = 0;   // Cmd-Q: unwind the pump, do not dispatch.
          break;
        }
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
// The window's contentView is an OsuiDropView — a plain NSView "container"
// (so several widgets can live inside one window instead of replacing each
// other) that doubles as the surface drop target: it registers for the custom
// surface-drag type and fires the window's drop callback when one lands.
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

      OsuiDropView *container = [[OsuiDropView alloc] initWithFrame:frame];
      container.windowHandle = (jlong)(intptr_t)win;
      container.autoresizingMask = NSViewWidthSizable | NSViewHeightSizable;
      [container registerForDraggedTypes:@[osui_surface_drag_type()]];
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
// Window panel-drop callback registration
// ---------------------------------------------------------------------------
// The same shape as the close registration: at most one registration per
// native handle; a NULL callback removes it. The window's content view is the
// drop target — it fires this callback when an IDE surface lands on the window.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetDropCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_windowDropCount; i++) {
    if (g_windowDrops[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_windowDrops[slot].callback) (*env)->DeleteGlobalRef(env, g_windowDrops[slot].callback);
      if (slot != g_windowDropCount - 1) g_windowDrops[slot] = g_windowDrops[g_windowDropCount - 1];
      memset(&g_windowDrops[g_windowDropCount - 1], 0, sizeof(OsuiWindowDropReg));
      g_windowDropCount--;
    }
  } else {
    if (slot < 0) {
      if (g_windowDropCount == g_windowDropCap) {
        int newCap = g_windowDropCap ? g_windowDropCap * 2 : 16;
        OsuiWindowDropReg *grown = (OsuiWindowDropReg *)realloc(g_windowDrops,
            (size_t)newCap * sizeof(OsuiWindowDropReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_windowDrops   = grown;
        g_windowDropCap = newCap;
      }
      slot = g_windowDropCount++;
      memset(&g_windowDrops[slot], 0, sizeof(OsuiWindowDropReg));
    }
    if (g_windowDrops[slot].callback) (*env)->DeleteGlobalRef(env, g_windowDrops[slot].callback);
    g_windowDrops[slot].handle   = handle;
    g_windowDrops[slot].callback = (*env)->NewGlobalRef(env, callback);
  }

  pthread_mutex_unlock(&g_lock);
}

// Drops `data` onto the window as if the user dropped an IDE surface on it: a
// minimal NSDraggingInfo stand-in carrying the payload on the surface-drag type
// drives the content view's real performDragOperation: (the same pattern the
// mouse drop helper uses), so the real handler — payload read and dispatch
// included — is exercised rather than bypassed. For tests.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateWindowDrop(JNIEnv *env, jobject thiz,
    jlong handle, jstring data, jint x, jint y) {
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  NSString *nsData = osui_nsstring(env, data, "");
  osui_on_main(^{
    @autoreleasepool {
      NSView *content = [win contentView];
      if (![content isKindOfClass:[OsuiDropView class]]) return;
      OsuiSimulatedDrag *info =
          [[OsuiSimulatedDrag alloc] initWithData:nsData
                                             type:osui_surface_drag_type()
                                         location:NSMakePoint(x, y)];
      // The stand-in answers only the members the handler reads, so it is
      // passed as a plain id (the cast is compile-time only; the real drag
      // objects AppKit passes answer the whole protocol).
      [(OsuiDropView *)content performDragOperation:(id)info];
      [info release];   // balance the alloc above
    }
  });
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
// Window appearance — follow the OS, or force light / dark
// ---------------------------------------------------------------------------
// An NSWindow's `appearance` (the NSAppearanceCustomization protocol) is nil
// while the window follows the system; setting one forces that appearance on
// the window and everything inside it. The osui.common.Appearance jniValue:
// 0=system (nil — follow the OS again), 1=light, 2=dark.
//
// `+[NSAppearance appearanceNamed:]` hands back an AUTORELEASED object — a
// retainCount probe across an autorelease-pool drain confirmed it — so the
// strong `appearance` property's own retain is the only one kept and there is
// nothing for this module to release.

// An NSAppearance's name -> osui.common.Appearance jniValue: 1=light,
// 2=dark, 0 for anything else (including no appearance at all).
static jint osui_appearance_code(NSAppearance *appearance) {
  if (!appearance) return 0;
  NSString *name = [appearance name];
  if ([name isEqualToString:NSAppearanceNameDarkAqua]) return 2;
  if ([name isEqualToString:NSAppearanceNameAqua]) return 1;
  return 0;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetAppearance(JNIEnv *env,
    jobject thiz, jlong handle, jint appearance) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      NSAppearance *named = nil;
      if (appearance == 1) {
        named = [NSAppearance appearanceNamed:NSAppearanceNameAqua];
      } else if (appearance == 2) {
        named = [NSAppearance appearanceNamed:NSAppearanceNameDarkAqua];
      }
      // Anything else (0): nil — the window follows the OS again.
      [win setAppearance:named];
    }
  });
}

// The forced appearance when one is set, else the appearance the window
// resolves to while it follows the system (`effectiveAppearance`, which
// inherits the app's — the OS's — appearance).
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nWindowGetAppearance(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  __block jint code = 0;
  if (win) {
    osui_on_main(^{
      @autoreleasepool {
        NSAppearance *forced = [win appearance];
        if (forced) {
          code = osui_appearance_code(forced);
        } else {
          NSAppearance *eff = [win effectiveAppearance];
          NSString *name = [eff name];
          code = ([name isEqualToString:NSAppearanceNameDarkAqua]) ? 2 : 1;
        }
      }
    });
  }
  return code;
}

