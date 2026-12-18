/*
 * osui macOS native module — shared core.
 *
 * Defines the global state, helpers and event dispatchers declared in
 * osui_internal.h. Every widget file (osui_<widget>.m) links against this
 * translation unit; the JNI entry points themselves live in the widget files.
 *
 * See osui_internal.h for the threading model and the event-dispatch contract.
 */

#include "osui_internal.h"

// ---------------------------------------------------------------------------
// Global state
// ---------------------------------------------------------------------------
JavaVM *g_vm = NULL;
pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;

OsuiCallbackReg *g_cbs = NULL;   // action callbacks, per button
int g_cbCount = 0;
int g_cbCap   = 0;

OsuiCloseReg *g_closes = NULL;   // close callbacks, per window
int g_closeCount = 0;
int g_closeCap   = 0;

OsuiWindowDropReg *g_windowDrops = NULL;   // panel-drop callbacks, per window
int g_windowDropCount = 0;
int g_windowDropCap   = 0;

OsuiSurfaceDragEndReg *g_surfaceDragEnds = NULL;
int g_surfaceDragEndCount = 0;
int g_surfaceDragEndCap = 0;

OsuiTextReg *g_texts = NULL;   // text-change callbacks, per text field
int g_textCount = 0;
int g_textCap   = 0;

NSMutableDictionary *g_textTargets = NULL;
NSMutableDictionary *g_areaTargets = NULL;
NSMutableDictionary *g_listTargets = NULL;
NSMutableDictionary *g_tableTargets = NULL;
NSMutableDictionary *g_treeTargets = NULL;
NSMutableDictionary *g_browserTargets = NULL;
NSMutableDictionary *g_sliderTargets = NULL;
NSMutableDictionary *g_progressTargets = NULL;
NSMutableDictionary *g_spinTargets = NULL;
NSMutableDictionary *g_dateTargets = NULL;
NSMutableDictionary *g_colorTargets = NULL;
NSMutableDictionary *g_fontTargets = NULL;
NSMutableDictionary *g_fileTargets = NULL;
NSMutableDictionary *g_ratingTargets = NULL;
NSMutableDictionary *g_calendarTargets = NULL;
NSMutableDictionary *g_boxTargets = NULL;
NSMutableDictionary *g_stackTargets = NULL;
NSMutableDictionary *g_tabTargets = NULL;
NSMutableDictionary *g_splitTargets = NULL;
NSMutableDictionary *g_toolbarTargets = NULL;
NSMutableDictionary *g_dialogTargets = NULL;
NSMutableDictionary *g_alertTargets = NULL;
NSMutableDictionary *g_contextMenuViews = NULL;

OsuiToggleReg *g_toggles = NULL;   // toggle callbacks, per check box
int g_toggleCount = 0;
int g_toggleCap   = 0;

OsuiSelectionReg *g_selections = NULL;   // selection callbacks, per combo box
int g_selectionCount = 0;
int g_selectionCap   = 0;

OsuiActivationReg *g_activations = NULL;   // activation callbacks, per tree
int g_activationCount = 0;
int g_activationCap   = 0;

OsuiValueReg *g_values = NULL;   // value-change callbacks, per slider
int g_valueCount = 0;
int g_valueCap   = 0;

OsuiDateReg *g_dates = NULL;   // date-change callbacks, per date picker
int g_dateCount = 0;
int g_dateCap   = 0;

OsuiColorReg *g_colors = NULL;   // colour-change callbacks, per colour well
int g_colorCount = 0;
int g_colorCap   = 0;

OsuiFontReg *g_fonts = NULL;   // font-change callbacks, per font chooser
int g_fontCount = 0;
int g_fontCap   = 0;

OsuiFileReg *g_files = NULL;   // file-chosen callbacks, per file chooser
int g_fileCount = 0;
int g_fileCap   = 0;

OsuiDialogReg *g_dialogs = NULL;   // dismiss callbacks, per dialog
int g_dialogCount = 0;
int g_dialogCap   = 0;

OsuiAlertReg *g_alerts = NULL;   // button callbacks, per alert
int g_alertCount = 0;
int g_alertCap   = 0;

OsuiRatingReg *g_ratings = NULL;   // rating-change callbacks, per rating control
int g_ratingCount = 0;
int g_ratingCap   = 0;

OsuiTimerReg *g_ticks = NULL;   // tick callbacks, per timer
int g_tickCount = 0;
int g_tickCap   = 0;

OsuiKeyReg *g_keys = NULL;   // key callbacks, per keyboard
int g_keyCount = 0;
int g_keyCap   = 0;

OsuiFocusReg *g_focuses = NULL;   // focus callbacks, per focus component
int g_focusCount = 0;
int g_focusCap   = 0;

OsuiMouseReg *g_mouses = NULL;   // mouse callbacks, per mouse component
int g_mouseCount = 0;
int g_mouseCap   = 0;

volatile int g_pending_selections = 0;

volatile int g_loopRunning = 0;   // 1 while the event pump is live
volatile int g_loopEntered = 0;   // 1 once the pump has started

NSMutableArray *g_windows = NULL;

void osui_store_vm(JNIEnv *env) {
  (*env)->GetJavaVM(env, &g_vm);
}

// Run a block on the AppKit main thread synchronously.
void osui_on_main(void (^block)(void)) {
  if ([NSThread isMainThread]) {
    block();
  } else {
    dispatch_sync(dispatch_get_main_queue(), block);
  }
}

// Pump the main run loop until `cond` holds, or `timeout` seconds elapse.
void osui_pump_until(BOOL (^cond)(void), NSTimeInterval timeout) {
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
NSString *osui_nsstring(JNIEnv *env, jstring s, const char *fallback) {
  if (!s) return [NSString stringWithUTF8String:fallback];
  const char *c = (*env)->GetStringUTFChars(env, s, NULL);
  if (!c) return [NSString stringWithUTF8String:fallback];
  NSString *out = [NSString stringWithUTF8String:c];
  (*env)->ReleaseStringUTFChars(env, s, c);
  return out ? out : [NSString stringWithUTF8String:fallback];
}

// Remember a window so it can be inspected between calls.
void osui_track_window(NSWindow *win) {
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
int osui_visible_window_count(void) {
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

NSView *osui_container_view(id parent) {
  if ([parent isKindOfClass:[NSWindow class]]) {
    return [(NSWindow *)parent contentView];
  }
  if ([parent isKindOfClass:[NSView class]]) {
    return (NSView *)parent;
  }
  return nil;
}

void osui_attach_view(id parent, NSView *view) {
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

NSTextAlignment osui_ns_text_alignment(jint alignment) {
  switch (alignment) {
    case 1: return NSTextAlignmentCenter;
    case 2: return NSTextAlignmentRight;
    default: return NSTextAlignmentLeft;
  }
}

jint osui_jni_text_alignment(NSTextAlignment alignment) {
  switch (alignment) {
    case NSTextAlignmentCenter: return 1;
    case NSTextAlignmentRight: return 2;
    default: return 0;
  }
}

NSInteger osui_ns_check_state(jint state) {
  switch (state) {
    case 1: return NSControlStateValueOn;
    case 2: return NSControlStateValueMixed;
    default: return NSControlStateValueOff;
  }
}

jint osui_jni_check_state(NSInteger state) {
  switch (state) {
    case NSControlStateValueOn: return 1;
    case NSControlStateValueMixed: return 2;
    default: return 0;
  }
}

// osui.common.KeyModifiers bits -> NSEventModifierFlags (for synthesising).
// Shared by the keyboard, the text area (key events) and menu items (key
// equivalents), so every path maps the same bits the same way.
NSEventModifierFlags osui_cocoa_modifiers(jint mods) {
  NSEventModifierFlags f = 0;
  if (mods & OSUI_KEY_SHIFT)   f |= NSEventModifierFlagShift;
  if (mods & OSUI_KEY_CONTROL) f |= NSEventModifierFlagControl;
  if (mods & OSUI_KEY_ALT)     f |= NSEventModifierFlagOption;
  if (mods & OSUI_KEY_META)    f |= NSEventModifierFlagCommand;
  return f;
}

// NSEventModifierFlags -> osui.common.KeyModifiers bits (for reporting).
jint osui_key_modifiers(NSEventModifierFlags flags) {
  jint m = 0;
  if (flags & NSEventModifierFlagShift)   m |= OSUI_KEY_SHIFT;
  if (flags & NSEventModifierFlagControl) m |= OSUI_KEY_CONTROL;
  if (flags & NSEventModifierFlagOption)  m |= OSUI_KEY_ALT;
  if (flags & NSEventModifierFlagCommand) m |= OSUI_KEY_META;
  return m;
}

// ---------------------------------------------------------------------------
// Action (click) dispatch
// ---------------------------------------------------------------------------
void osui_fire_click(jlong handle) {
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
void osui_fire_close(jlong handle) {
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
// Text-change dispatch
// ---------------------------------------------------------------------------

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
void osui_fire_text_change(jlong handle, NSString *oldValue, NSString *newValue) {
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
// Toggle dispatch
// ---------------------------------------------------------------------------

// Dispatch a toggle to the Scala callback registered for `handle`.
void osui_fire_toggle(jlong handle, jint oldState, jint newState) {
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
// Selection dispatch
// ---------------------------------------------------------------------------

// Dispatch a selection to the Scala callback registered for `handle`.
void osui_fire_selection(jlong handle, jint index) {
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
// Activation dispatch
// ---------------------------------------------------------------------------

// Dispatch an item activation (a double-click on a tree node) to the Scala
// callback registered for `handle`. Same shape as the selection dispatch: the
// registered callback's `onItemActivated(I)V` method is resolved once and
// cached, and exceptions from the Scala side are described and cleared so a
// listener failure never takes the UI down with it.
void osui_fire_activation(jlong handle, jint index) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_activationCount; i++) {
    if (g_activations[i].handle == handle) { cb = g_activations[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID activationMethod = NULL;   // ActivationCallback.onItemActivated(I)V
  if (activationMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/ActivationCallback");
    if (decl) activationMethod = (*je)->GetMethodID(je, decl, "onItemActivated", "(I)V");
  }

  if (activationMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, activationMethod, (jint)index);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Value-change dispatch
// ---------------------------------------------------------------------------

// Dispatch a value change to the Scala callback registered for `handle`.
void osui_fire_value_change(jlong handle, jdouble oldValue, jdouble newValue) {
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
// Date-change dispatch
// ---------------------------------------------------------------------------

// Dispatch a date change to the Scala callback registered for `handle`.
void osui_fire_date_change(jlong handle, jlong oldValue, jlong newValue) {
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

// ---------------------------------------------------------------------------
// Colour-change dispatch
// ---------------------------------------------------------------------------

// Dispatch a colour change to the Scala callback registered for `handle`. Each
// colour is passed as a 4-element jdoubleArray of sRGB components.
void osui_fire_color_change(jlong handle,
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
// Font-change dispatch
// ---------------------------------------------------------------------------

// Dispatch a font change to the Scala callback registered for `handle`. The
// fonts are passed as family strings and point sizes.
void osui_fire_font_change(jlong handle, NSString *oldFamily, double oldSize,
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
    if (decl) {
      fontMethod = (*je)->GetMethodID(je, decl, "onFontChanged",
          "(Ljava/lang/String;DLjava/lang/String;D)V");
    }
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
// File-chosen dispatch
// ---------------------------------------------------------------------------

// Dispatch a picked path to the Scala callback registered for `handle`.
void osui_fire_file_chosen(jlong handle, NSString *path) {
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
// Dialog-dismiss dispatch
// ---------------------------------------------------------------------------

// Dispatch a dismissal code to the Scala callback registered for `handle`. The
// code rides as the payload: the registration is keyed by handle, so the
// callback only needs the code itself.
void osui_fire_dialog_dismiss(jlong handle, jint code) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_dialogCount; i++) {
    if (g_dialogs[i].handle == handle) { cb = g_dialogs[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  // The methodID is taken from the callback's INTERFACE, not its runtime
  // class, so one cached method serves every dialog. The signature is (I)V —
  // just the dismissal code.
  static jmethodID dismissMethod = NULL;   // DialogCallback.onDialogDismissed(I)V
  if (dismissMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/DialogCallback");
    if (decl) dismissMethod = (*je)->GetMethodID(je, decl, "onDialogDismissed", "(I)V");
  }

  if (dismissMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, dismissMethod, (jint)code);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Alert-button dispatch
// ---------------------------------------------------------------------------

// Dispatch a clicked alert button's index to the Scala callback registered for
// `handle`. The index rides as the payload: the registration is keyed by
// handle, so the callback only needs the index itself.
void osui_fire_alert_button(jlong handle, jint buttonIndex) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_alertCount; i++) {
    if (g_alerts[i].handle == handle) { cb = g_alerts[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  // The methodID is taken from the callback's INTERFACE, not its runtime
  // class, so one cached method serves every alert. The signature is (I)V —
  // just the clicked button's index.
  static jmethodID buttonMethod = NULL;   // AlertCallback.onAlertButton(I)V
  if (buttonMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/AlertCallback");
    if (decl) buttonMethod = (*je)->GetMethodID(je, decl, "onAlertButton", "(I)V");
  }

  if (buttonMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, buttonMethod, (jint)buttonIndex);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Rating dispatch
// ---------------------------------------------------------------------------

// Dispatch a rating to the Scala callback registered for `handle`.
void osui_fire_rating(jlong handle, jint rating) {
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
// Tick dispatch
// ---------------------------------------------------------------------------

// Dispatch a tick to the Scala callback registered for `handle`. Called on
// the timer's own GCD queue — a periodic callback is time-driven, not
// AppKit-driven — so this is the one dispatcher whose caller is never an
// AppKit thread; the attach/detach below carries it to the JVM from that
// thread (the same path the main-queue threads already take).
void osui_fire_tick(jlong handle) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_tickCount; i++) {
    if (g_ticks[i].handle == handle) { cb = g_ticks[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  static jmethodID tickMethod = NULL;   // TickCallback.onTick()V
  if (tickMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/TickCallback");
    if (decl) tickMethod = (*je)->GetMethodID(je, decl, "onTick", "()V");
  }

  if (tickMethod != NULL) {
    (*je)->CallVoidMethod(je, cb, tickMethod);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Key dispatch
// ---------------------------------------------------------------------------

// Dispatch a key press (isDown) or release to the Scala callback registered
// for `handle`. One callback carries both directions: the dispatcher picks the
// down or the up method of the KeyCallback contract from `isDown`. The key
// text rides as a jstring built from the NSString the view extracted from the
// event; the modifiers ride as the osui.common.KeyModifiers bitmask the view
// mapped the toolkit's flags onto.
void osui_fire_key(jlong handle, NSString *key, jint keyCode, jint modifiers,
    jboolean isDown) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_keyCount; i++) {
    if (g_keys[i].handle == handle) { cb = g_keys[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  // The methodIDs are taken from the callback's INTERFACE, not its runtime
  // class, so one cached pair serves every keyboard. Both are resolved from
  // the same FindClass; either missing is retried on the next fire. The
  // signature is (JLjava/lang/String;II)V — the handle, the key text, the
  // keycode and the modifier bits, in that order.
  static jmethodID keyDownMethod = NULL;   // KeyCallback.onKeyDown(JLjava/lang/String;II)V
  static jmethodID keyUpMethod   = NULL;   // KeyCallback.onKeyUp(JLjava/lang/String;II)V
  if (keyDownMethod == NULL || keyUpMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/KeyCallback");
    if (decl) {
      if (keyDownMethod == NULL)
        keyDownMethod = (*je)->GetMethodID(je, decl, "onKeyDown",
            "(JLjava/lang/String;II)V");
      if (keyUpMethod == NULL)
        keyUpMethod = (*je)->GetMethodID(je, decl, "onKeyUp",
            "(JLjava/lang/String;II)V");
    }
  }

  jmethodID method = isDown ? keyDownMethod : keyUpMethod;
  if (method != NULL) {
    jstring jKey = (*je)->NewStringUTF(je, [key UTF8String]);
    (*je)->CallVoidMethod(je, cb, method, (jlong)handle, jKey,
        (jint)keyCode, (jint)modifiers);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
    if (jKey) (*je)->DeleteLocalRef(je, jKey);
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Focus dispatch
// ---------------------------------------------------------------------------

// Dispatch a focus-gained / focus-lost to the Scala callback registered for
// `handle`. One callback carries both directions: the dispatcher picks the
// gained or the lost method of the FocusCallback contract from `focused`. The
// view overrides becomeFirstResponder / resignFirstResponder — the real
// AppKit focus hooks — and each fires this dispatcher, so a real focus change
// and a simulated one take the same path.
void osui_fire_focus(jlong handle, jboolean focused) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_focusCount; i++) {
    if (g_focuses[i].handle == handle) { cb = g_focuses[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  // The methodIDs are taken from the callback's INTERFACE, not its runtime
  // class, so one cached pair serves every focus component. Both share the
  // signature (J)V — just the native handle.
  static jmethodID gainedMethod = NULL;   // FocusCallback.onFocusGained(J)V
  static jmethodID lostMethod   = NULL;   // FocusCallback.onFocusLost(J)V
  if (gainedMethod == NULL || lostMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/FocusCallback");
    if (decl) {
      if (gainedMethod == NULL)
        gainedMethod = (*je)->GetMethodID(je, decl, "onFocusGained", "(J)V");
      if (lostMethod == NULL)
        lostMethod = (*je)->GetMethodID(je, decl, "onFocusLost", "(J)V");
    }
  }

  jmethodID method = focused ? gainedMethod : lostMethod;
  if (method != NULL) {
    (*je)->CallVoidMethod(je, cb, method, (jlong)handle);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// ---------------------------------------------------------------------------
// Mouse dispatch
// ---------------------------------------------------------------------------

// Dispatch a mouse gesture to the Scala callback registered for `handle`. The
// one callback carries all four gestures: the dispatcher picks the
// press / release / move / drag method of the MouseCallback contract from
// `kind`. The coordinates ride as the point local to the widget (the view
// converted the event's window-relative location onto itself), the button as
// an osui.common.MouseButton jniValue derived from the event's type, and the
// modifiers as the osui.common.KeyModifiers bitmask the view mapped the
// toolkit's flags onto.
void osui_fire_mouse(jlong handle, jdouble x, jdouble y, jint button,
    jint clickCount, jint modifiers, jint kind) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_mouseCount; i++) {
    if (g_mouses[i].handle == handle) { cb = g_mouses[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  // The methodIDs are taken from the callback's INTERFACE, not its runtime
  // class, so one cached set serves every mouse. All four gestures share the
  // signature (JDDIII)V — the handle, the x, the y, the button, the click
  // count and the modifier bits, in that order.
  static jmethodID pressMethod   = NULL;   // MouseCallback.onMousePress(JDDIII)V
  static jmethodID releaseMethod = NULL;   // MouseCallback.onMouseRelease(JDDIII)V
  static jmethodID moveMethod    = NULL;   // MouseCallback.onMouseMove(JDDIII)V
  static jmethodID dragMethod    = NULL;   // MouseCallback.onMouseDrag(JDDIII)V
  if (pressMethod == NULL || releaseMethod == NULL || moveMethod == NULL ||
      dragMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/MouseCallback");
    if (decl) {
      if (pressMethod == NULL)
        pressMethod = (*je)->GetMethodID(je, decl, "onMousePress",
            "(JDDIII)V");
      if (releaseMethod == NULL)
        releaseMethod = (*je)->GetMethodID(je, decl, "onMouseRelease",
            "(JDDIII)V");
      if (moveMethod == NULL)
        moveMethod = (*je)->GetMethodID(je, decl, "onMouseMove",
            "(JDDIII)V");
      if (dragMethod == NULL)
        dragMethod = (*je)->GetMethodID(je, decl, "onMouseDrag",
            "(JDDIII)V");
    }
  }

  jmethodID method = NULL;
  switch (kind) {
    case OSUI_MOUSE_PRESS:   method = pressMethod;   break;
    case OSUI_MOUSE_RELEASE: method = releaseMethod; break;
    case OSUI_MOUSE_MOVE:    method = moveMethod;    break;
    case OSUI_MOUSE_DRAG:    method = dragMethod;    break;
  }
  if (method != NULL) {
    (*je)->CallVoidMethod(je, cb, method, (jlong)handle, (jdouble)x,
        (jdouble)y, (jint)button, (jint)clickCount, (jint)modifiers);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// Dispatch a drop to the Scala callback registered for `handle`. The payload
// rides as a jstring built from the NSString the view read off the drag
// pasteboard.
void osui_fire_drop(jlong handle, NSString *data) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_mouseCount; i++) {
    if (g_mouses[i].handle == handle) { cb = g_mouses[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  // The methodID is taken from the callback's INTERFACE, not its runtime
  // class, so one cached method serves every mouse. The signature is
  // (JLjava/lang/String;)V — the handle and the dropped payload's text.
  static jmethodID dropMethod = NULL;   // MouseCallback.onDrop(JLjava/lang/String;)V
  if (dropMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/MouseCallback");
    if (decl)
      dropMethod = (*je)->GetMethodID(je, decl, "onDrop",
          "(JLjava/lang/String;)V");
  }

  if (dropMethod != NULL) {
    jstring jData = (*je)->NewStringUTF(je, [data UTF8String]);
    (*je)->CallVoidMethod(je, cb, dropMethod, (jlong)handle, jData);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
    if (jData) (*je)->DeleteLocalRef(je, jData);
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

// The custom drag type IDE surfaces carry. A string literal is a compile-time
// constant, so it is never released (the module's no-release convention).
NSString *osui_surface_drag_type(void) {
  return @"osui.ide.surface.drag";
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSurfaceDragEndSetCallback(
    JNIEnv *env, jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);
  pthread_mutex_lock(&g_lock);
  int slot = -1;
  for (int i = 0; i < g_surfaceDragEndCount; i++) {
    if (g_surfaceDragEnds[i].handle == handle) {
      slot = i;
      break;
    }
  }
  if (callback == NULL) {
    if (slot >= 0) {
      (*env)->DeleteGlobalRef(env, g_surfaceDragEnds[slot].callback);
      if (slot != g_surfaceDragEndCount - 1)
        g_surfaceDragEnds[slot] = g_surfaceDragEnds[g_surfaceDragEndCount - 1];
      g_surfaceDragEndCount--;
    }
  } else if (slot >= 0) {
    (*env)->DeleteGlobalRef(env, g_surfaceDragEnds[slot].callback);
    g_surfaceDragEnds[slot].callback = (*env)->NewGlobalRef(env, callback);
  } else {
    if (g_surfaceDragEndCount == g_surfaceDragEndCap) {
      g_surfaceDragEndCap = g_surfaceDragEndCap ? g_surfaceDragEndCap * 2 : 8;
      g_surfaceDragEnds = (OsuiSurfaceDragEndReg *)realloc(
          g_surfaceDragEnds, (size_t)g_surfaceDragEndCap * sizeof(OsuiSurfaceDragEndReg));
    }
    g_surfaceDragEnds[g_surfaceDragEndCount].handle = handle;
    g_surfaceDragEnds[g_surfaceDragEndCount].callback =
        (*env)->NewGlobalRef(env, callback);
    g_surfaceDragEndCount++;
  }
  pthread_mutex_unlock(&g_lock);
}

// Dispatch the payload of a surface drag that ended outside an IDE window.
void osui_fire_surface_drag_end(jlong handle, NSString *payload) {
  if (g_vm == NULL) return;
  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_surfaceDragEndCount; i++) {
    if (g_surfaceDragEnds[i].handle == handle) {
      cb = g_surfaceDragEnds[i].callback;
      break;
    }
  }
  pthread_mutex_unlock(&g_lock);
  if (cb == NULL) return;

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }
  static jmethodID method = NULL;
  if (method == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/SurfaceDragEndCallback");
    if (decl)
      method = (*je)->GetMethodID(je, decl, "onDragEnded", "(JLjava/lang/String;)V");
  }
  if (method != NULL) {
    jstring jPayload = (*je)->NewStringUTF(je, [payload UTF8String]);
    (*je)->CallVoidMethod(je, cb, method, (jlong)handle, jPayload);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
    if (jPayload) (*je)->DeleteLocalRef(je, jPayload);
  }
  if (attached) (*g_vm)->DetachCurrentThread(NULL);
}

// Dispatch a surface drop to the Scala callback registered for `handle` (the
// window the drop landed on). Mirrors osui_fire_drop: the table lookup runs
// under the lock, the methodID is taken from the callback's INTERFACE (one
// cached method serves every window), and the payload rides as a jstring
// built from the NSString the drop view read off the drag pasteboard.
void osui_fire_window_drop(jlong handle, NSString *data) {
  if (g_vm == NULL) return;

  jobject cb = NULL;
  pthread_mutex_lock(&g_lock);
  for (int i = 0; i < g_windowDropCount; i++) {
    if (g_windowDrops[i].handle == handle) { cb = g_windowDrops[i].callback; break; }
  }
  pthread_mutex_unlock(&g_lock);

  if (cb == NULL) return;   // no Scala listener attached

  JNIEnv *je = NULL;
  int attached = 0;
  if ((*g_vm)->GetEnv(g_vm, (void **)&je, JNI_VERSION_1_8) == JNI_EDETACHED) {
    if ((*g_vm)->AttachCurrentThread(g_vm, (void **)&je, NULL) != JNI_OK) return;
    attached = 1;
  }

  // The signature is (JLjava/lang/String;)V — the window handle and the
  // dropped payload's text.
  static jmethodID windowDropMethod = NULL;   // WindowDropCallback.onDrop(JLjava/lang/String;)V
  if (windowDropMethod == NULL) {
    jclass decl = (*je)->FindClass(je, "osui/macos/WindowDropCallback");
    if (decl)
      windowDropMethod = (*je)->GetMethodID(je, decl, "onDrop",
          "(JLjava/lang/String;)V");
  }

  if (windowDropMethod != NULL) {
    jstring jData = (*je)->NewStringUTF(je, [data UTF8String]);
    (*je)->CallVoidMethod(je, cb, windowDropMethod, (jlong)handle, jData);
    if ((*je)->ExceptionCheck(je)) {
      (*je)->ExceptionDescribe(je);
      (*je)->ExceptionClear(je);
    }
    if (jData) (*je)->DeleteLocalRef(je, jData);
  }

  if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}