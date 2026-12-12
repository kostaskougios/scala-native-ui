// List box — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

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

// Releases what the target owns: the item list and the enclosing scroll view.
// The disposal module releases the target when the list box is disposed; the
// scroll view — what the parent actually holds — goes with it.
- (void)dealloc {
  [_items release];
  [_scrollView release];
  [super dealloc];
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

