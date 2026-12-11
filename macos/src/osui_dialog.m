// Dialog windows (modal / modeless) and alert / message box — part of the
// os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Dialog windows (modal / modeless)
//
// A dialog is a top-level NSWindow that the application fills and dismisses
// itself. It can be shown two ways:
//
//   * modelessly — nDialogOpen orders the window front and returns;
//   * modally    — nDialogExec enters a modal session (runModalForWindow:)
//     and blocks the calling thread until the dialog is dismissed.
//
// The dismissal is driven by nDialogDismiss with a result code. A modal
// session blocks the thread that entered it, so it can only be ended from
// elsewhere: the modal loop services the main queue, and every AppKit call is
// marshalled there, so a dismissal issued from another thread lands inside the
// session and ends it with the code it carries.
//
// The dismissal is reported exactly once per dismiss:
//   * on the modal path nDialogExec fires the callback once the session has
//     ended, so the report rides the same thread and ordering as exec's
//     return value;
//   * on the modeless / simulate path the target fires it directly.
//
// The window is titled but deliberately has no close button: a dialog ends
// only through a dismissal, which reports a code, and a title-bar close would
// bypass that contract. (NSAlert — the message box below — has the same
// property.)
//
// Lifetime: the window and its target are created with alloc/init and
// deliberately never released (this module is compiled without ARC), so they
// outlive the Scala wrapper that serves them.
// ---------------------------------------------------------------------------

@interface OsuiDialogTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// Whether a modal session (nDialogExec) is live against this dialog's window.
/// While it is, a dismissal ends the session instead of reporting directly.
@property(nonatomic) BOOL modalActive;

/// Hide the dialog and end any live modal session with `code`. Reports the
/// dismissal only when no session is live — on the modal path nDialogExec
/// reports once the session has ended.
- (void)osuiDismissWithCode:(jint)code;
@end

@implementation OsuiDialogTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _modalActive = NO;
  }
  return self;
}

- (void)osuiDismissWithCode:(jint)code {
  NSWindow *win = (NSWindow *)(intptr_t)self->handle;
  [win orderOut:nil];
  if (self.modalActive) {
    // The session ends here; nDialogExec reports the dismissal once it has.
    [NSApp stopModalWithCode:code];
  } else {
    osui_fire_dialog_dismiss(self->handle, code);
  }
}

@end

// The target for the dialog with the given handle, or NULL. Must be called on
// the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiDialogTarget *osui_dialog_target(jlong handle) {
  if (!g_dialogTargets) return NULL;
  OsuiDialogTarget *t = g_dialogTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiDialogTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Dialog JNI functions
// ---------------------------------------------------------------------------
// A dialog's geometry is reported as the *content* area, not the whole frame,
// exactly like a [[osui.ui.Window]]: a titled window's frame includes the
// title bar, and reporting the content rect keeps `bounds` in the coordinates
// the window was created with and makes Rectangle(x, y, w, h) round-trip
// exactly. AppKit's origin is the bottom-left corner and `y` grows upwards.

JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nDialogCreate(JNIEnv *env, jobject thiz,
    jstring title, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsTitle = osui_nsstring(env, title, "Dialog");
  __block NSWindow *win = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect content = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      // Titled only: the dialog ends only through a dismissal, which reports a
      // code, so it has no close button of its own.
      win = [[NSWindow alloc] initWithContentRect:content
                                        styleMask:NSWindowStyleMaskTitled
                                          backing:NSBackingStoreBuffered
                                            defer:NO];
      [win setTitle:nsTitle];
      // A close would only hide the window; the handle must stay valid.
      [win setReleasedWhenClosed:NO];

      OsuiDialogTarget *target = [[OsuiDialogTarget alloc]
          initWithHandle:(jlong)(intptr_t)win];

      if (!g_dialogTargets) g_dialogTargets = [[NSMutableDictionary alloc] init];
      g_dialogTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)win]] = target;
    }
  });
  return (jlong)(intptr_t)win;
}

// Show the dialog modelessly. Unlike Window.open this does not re-centre: a
// dialog's position is the geometry it was created with, and opening must not
// move it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogOpen(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      [win makeKeyAndOrderFront:nil];
      [NSApp activateIgnoringOtherApps:YES];
    }
  });
}

// Run the dialog modally: enter a modal session and block until the dialog is
// dismissed, then report the dismissal and return its code.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nDialogExec(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return -1;

  __block jint code = -1;
  __block BOOL found = NO;
  osui_on_main(^{
    @autoreleasepool {
      OsuiDialogTarget *target = osui_dialog_target(handle);
      if (!target) return;
      found = YES;
      // The flag guards stopModalWithCode: — a dismissal that arrives while no
      // session is live must not end one that was never entered.
      target.modalActive = YES;
      code = [NSApp runModalForWindow:win];
      target.modalActive = NO;
    }
  });

  // Report once the session has ended, on the thread that ran exec, so the
  // report rides the same ordering as the return value.
  if (found) osui_fire_dialog_dismiss(handle, code);
  return code;
}

// Dismiss the dialog with `code`: hide it and end any live modal session. The
// report itself is made by the target (modeless) or by nDialogExec (modal).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogDismiss(JNIEnv *env, jobject thiz,
    jlong handle, jint code) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiDialogTarget *target = osui_dialog_target(handle);
      if (target) [target osuiDismissWithCode:code];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [win setTitle:nsTitle];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nDialogTitle(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  __block NSString *t = @"";
  if (win) {
    osui_on_main(^{ t = [win title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nDialogIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return JNI_FALSE;
  __block BOOL visible = NO;
  osui_on_main(^{ visible = [win isVisible]; });
  return (jboolean)visible;
}

// Show / hide the dialog without dismissing it: orderFront / orderOut.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    if (visible) {
      [win orderFront:nil];
    } else {
      [win orderOut:nil];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)env;
  (void)thiz;
  NSWindow *win = (NSWindow *)(intptr_t)handle;
  if (!win) return;
  osui_on_main(^{
    @autoreleasepool {
      // Scala deals in the content area, so the content rect is expanded to
      // the whole frame before being handed to AppKit.
      NSRect content = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      [win setFrame:[win frameRectForContentRect:content] display:YES];
    }
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  NSWindow *win = (NSWindow *)(intptr_t)handle;
  __block NSRect content = NSZeroRect;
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

// ---------------------------------------------------------------------------
// Dialog: Scala dismiss callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogSetDismissCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_dialogCount; i++) {
    if (g_dialogs[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_dialogs[slot].callback) (*env)->DeleteGlobalRef(env, g_dialogs[slot].callback);
      if (g_dialogs[slot].cls)      (*env)->DeleteGlobalRef(env, g_dialogs[slot].cls);
      if (slot != g_dialogCount - 1) g_dialogs[slot] = g_dialogs[g_dialogCount - 1];
      memset(&g_dialogs[g_dialogCount - 1], 0, sizeof(OsuiDialogReg));
      g_dialogCount--;
    }
  } else {
    if (slot < 0) {
      if (g_dialogCount == g_dialogCap) {
        int newCap = g_dialogCap ? g_dialogCap * 2 : 16;
        OsuiDialogReg *grown = (OsuiDialogReg *)realloc(g_dialogs,
            (size_t)newCap * sizeof(OsuiDialogReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_dialogs   = grown;
        g_dialogCap = newCap;
      }
      slot = g_dialogCount++;
      memset(&g_dialogs[slot], 0, sizeof(OsuiDialogReg));
    }
    if (g_dialogs[slot].callback) (*env)->DeleteGlobalRef(env, g_dialogs[slot].callback);
    if (g_dialogs[slot].cls)      (*env)->DeleteGlobalRef(env, g_dialogs[slot].cls);
    g_dialogs[slot].handle   = handle;
    g_dialogs[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_dialogs[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: dismiss `code` as if the dialog had been dismissed.
//
// This routes the dismissal through the same target method the real dismissal
// reaches, so registration and dispatch are genuinely exercised. The whole
// path is synchronous, so the caller observes the event before this function
// returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateDialogDismiss(JNIEnv *env,
    jobject thiz, jlong handle, jint code) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiDialogTarget *target = osui_dialog_target(handle);
      if (target) [target osuiDismissWithCode:code];
    }
  });
}

// ---------------------------------------------------------------------------
// Alert / message box (NSAlert)
//
// An alert is a message box: a message, an optional informative sub-line and a
// row of buttons, run modally. nAlertExec enters NSAlert's own modal session
// and returns the clicked button's index (0-based, in the order the buttons
// were added). NSAlert reports the click as the clicked button's tag, and
// AppKit tags the buttons 1000, 1001, ... in the order they were added, so the
// index is the tag minus that base.
//
// The click is reported once the session has ended (on the thread that ran
// exec, so the report rides the same ordering as the return value); the
// simulate helper routes a click through the same dispatcher the real click
// reaches.
//
// An alert carries no accessibility label / role of its own — NSAlert does not
// respond to the accessibility selectors — so the generic hooks are a safe
// no-op for it (an empty label, an "AXUnknown" role).
//
// Lifetime: the NSAlert is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the Scala
// wrapper that serves it.
// ---------------------------------------------------------------------------

JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nAlertCreate(JNIEnv *env, jobject thiz,
    jstring message, jstring informativeText, jobjectArray buttons) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsMessage = osui_nsstring(env, message, "");
  NSString *nsInfo = osui_nsstring(env, informativeText, "");

  // Convert the button titles up front: a jobjectArray of jstring into an
  // NSArray of NSString. The titles are copied into the array, so the
  // temporary array can be released once the alert has been built.
  NSMutableArray *titles = [[NSMutableArray alloc] init];
  jsize n = buttons ? (*env)->GetArrayLength(env, buttons) : 0;
  for (jsize i = 0; i < n; i++) {
    jstring title = (jstring)(*env)->GetObjectArrayElement(env, buttons, i);
    [titles addObject:osui_nsstring(env, title, "")];
    if (title) (*env)->DeleteLocalRef(env, title);
  }

  __block NSAlert *alert = nil;
  osui_on_main(^{
    @autoreleasepool {
      alert = [[NSAlert alloc] init];
      [alert setMessageText:nsMessage];
      [alert setInformativeText:nsInfo];
      for (NSString *title in titles) {
        [alert addButtonWithTitle:title];
      }
    }
  });
  [titles release];
  return (jlong)(intptr_t)alert;
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nAlertGetMessage(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSAlert *alert = (NSAlert *)(intptr_t)handle;
  __block NSString *msg = @"";
  if (alert) {
    osui_on_main(^{ msg = [alert messageText]; });
  }
  if (!msg) msg = @"";
  return (*env)->NewStringUTF(env, [msg UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAlertSetMessage(JNIEnv *env, jobject thiz,
    jlong handle, jstring message) {
  (void)thiz;
  osui_store_vm(env);
  NSAlert *alert = (NSAlert *)(intptr_t)handle;
  if (!alert) return;
  NSString *nsMessage = osui_nsstring(env, message, "");
  osui_on_main(^{
    [alert setMessageText:nsMessage];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nAlertGetInformativeText(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSAlert *alert = (NSAlert *)(intptr_t)handle;
  __block NSString *text = @"";
  if (alert) {
    osui_on_main(^{ text = [alert informativeText]; });
  }
  if (!text) text = @"";
  return (*env)->NewStringUTF(env, [text UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAlertSetInformativeText(JNIEnv *env,
    jobject thiz, jlong handle, jstring text) {
  (void)thiz;
  osui_store_vm(env);
  NSAlert *alert = (NSAlert *)(intptr_t)handle;
  if (!alert) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [alert setInformativeText:nsText];
  });
}

// The button titles, in the order they were added.
//
// The buttons getter hands back an autoreleased copy of the button array, so
// its result must not be trusted to outlive the block it was read in (probe
// 27): the titles are copied into C strings inside the block, while the alert
// and its buttons are definitely alive, and the Java strings are built from
// those. Unlike the message / informative-text / title reads — which return
// ivars owned by the (never-released) alert — nothing here depends on the
// lifetime of an object returned across the block.
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nAlertGetButtons(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSAlert *alert = (NSAlert *)(intptr_t)handle;

  __block jsize count = 0;
  __block char **titles = NULL;   // strdup'd copies; freed below
  if (alert) {
    osui_on_main(^{
      NSArray *buttons = [alert buttons];
      count = (jsize)[buttons count];
      if (count > 0) {
        titles = (char **)calloc((size_t)count, sizeof(char *));
        if (!titles) {
          count = 0;
        } else {
          for (jsize i = 0; i < count; i++) {
            NSButton *button = (NSButton *)buttons[(NSUInteger)i];
            NSString *title = [button title];
            const char *utf8 = title ? [title UTF8String] : NULL;
            titles[i] = strdup(utf8 ? utf8 : "");
          }
        }
      }
    });
  }

  jclass stringClass = (*env)->FindClass(env, "java/lang/String");
  jobjectArray out = (*env)->NewObjectArray(env, count, stringClass, NULL);
  for (jsize i = 0; i < count; i++) {
    jstring title = (*env)->NewStringUTF(env, titles[i] ? titles[i] : "");
    (*env)->SetObjectArrayElement(env, out, i, title);
    (*env)->DeleteLocalRef(env, title);
    free(titles[i]);
  }
  if (titles) free(titles);
  return out;
}

// Run the alert modally: enter NSAlert's session and block until a button is
// clicked, then report the click and return the clicked button's index.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nAlertExec(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  NSAlert *alert = (NSAlert *)(intptr_t)handle;
  if (!alert) return -1;

  __block jint index = -1;
  __block BOOL found = NO;
  osui_on_main(^{
    @autoreleasepool {
      found = YES;
      // NSAlert reports the clicked button as its tag; AppKit tags the buttons
      // 1000, 1001, ... in the order they were added, so the index is the tag
      // minus that base.
      NSInteger tag = [alert runModal];
      index = (jint)(tag - 1000);
    }
  });

  // Report once the session has ended, on the thread that ran exec, so the
  // report rides the same ordering as the return value.
  if (found) osui_fire_alert_button(handle, index);
  return index;
}

// ---------------------------------------------------------------------------
// Alert: Scala button callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAlertSetButtonCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_alertCount; i++) {
    if (g_alerts[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_alerts[slot].callback) (*env)->DeleteGlobalRef(env, g_alerts[slot].callback);
      if (g_alerts[slot].cls)      (*env)->DeleteGlobalRef(env, g_alerts[slot].cls);
      if (slot != g_alertCount - 1) g_alerts[slot] = g_alerts[g_alertCount - 1];
      memset(&g_alerts[g_alertCount - 1], 0, sizeof(OsuiAlertReg));
      g_alertCount--;
    }
  } else {
    if (slot < 0) {
      if (g_alertCount == g_alertCap) {
        int newCap = g_alertCap ? g_alertCap * 2 : 16;
        OsuiAlertReg *grown = (OsuiAlertReg *)realloc(g_alerts,
            (size_t)newCap * sizeof(OsuiAlertReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_alerts   = grown;
        g_alertCap = newCap;
      }
      slot = g_alertCount++;
      memset(&g_alerts[slot], 0, sizeof(OsuiAlertReg));
    }
    if (g_alerts[slot].callback) (*env)->DeleteGlobalRef(env, g_alerts[slot].callback);
    if (g_alerts[slot].cls)      (*env)->DeleteGlobalRef(env, g_alerts[slot].cls);
    g_alerts[slot].handle   = handle;
    g_alerts[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_alerts[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: click `index` as if the user had clicked it.
//
// This routes the click through the same dispatcher the real click reaches, so
// registration and dispatch are genuinely exercised. The whole path is
// synchronous, so the caller observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateAlertButton(JNIEnv *env,
    jobject thiz, jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    osui_fire_alert_button(handle, index);
  });
}
