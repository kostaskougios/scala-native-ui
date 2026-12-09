// Segmented control — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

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

