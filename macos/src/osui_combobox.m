// Combo box — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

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
      // An `NSTextField` subclass built in code without a colour keeps the
      // toolkit's fixed default — a dark glyph that vanishes on a dark-mode
      // surface. `textColor` adapts: dark in light mode, light in dark mode.
      [combo setTextColor:[NSColor textColor]];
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

