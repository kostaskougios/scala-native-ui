// Outline / expandable list — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Outline / expandable list (columnar NSBrowser)
//
// The browser is the tree's flat node model rendered a different way: the same
// bezel-bordered scroll view and the same target-as-delegate shape, but the
// hierarchy is shown as COLUMNS instead of an indented tree. Selecting a node
// reveals its children in the next column (Finder's column view), so the
// "expand" of a branch is the pick itself and there is no separate
// expand/collapse state.
//
// The data model is the tree's: a FLAT list of nodes, each with a label and
// the flat index of its parent (`-1` marks a root), and every node is
// represented by a stable `NSNumber` item keyed by its flat index. The
// browser's item-based data source (the 10.6+ methods patterned after
// NSOutlineView's) asks for the children of an item and the object value of a
// cell, so the same two parallel arrays drive it: column k holds the children
// of the node selected in column k-1, and the root level (item nil) holds the
// roots. A standalone probe confirmed the items round-trip, that selecting a
// node with children loads the next column, that a leaf node opens no column,
// and — crucially — that a programmatic `selectRow:inColumn:` does NOT fire the
// control's action, so a programmatic write is silent by construction.
//
// Selection is the deepest selected node. The browser reports a user pick
// through its target/action mechanism (it is an NSControl; AppKit posts no
// selection-changed notification), so the target doubles as the action target
// and reads the selected node's flat index off `itemAtRow:inColumn:`. A
// re-pick of the already-selected node is not reported: the target remembers
// the last index it reported (`lastReportedIndex`) and the report stays silent
// when the index is unchanged. Programmatic writes move the selection (and the
// dedupe memory) without reporting.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the browser
// it serves. The browser holds its delegate and target as weak `assign`
// references, so the never-released target is what keeps them alive.
// ---------------------------------------------------------------------------

@interface OsuiBrowserTarget : NSObject <NSBrowserDelegate>
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The node labels, in flat order; the object-value data source renders one.
@property(nonatomic, retain) NSArray<NSString *> *labels;
/// The parent of each node, parallel to `labels`; `-1` marks a root.
@property(nonatomic, retain) NSArray<NSNumber *> *parents;
/// The stable browser items, one per node, keyed by the node's flat index.
@property(nonatomic, retain) NSArray<NSNumber *> *models;
/// The subset of `models` whose parent is `-1` — the root level.
@property(nonatomic, retain) NSArray<NSNumber *> *roots;
/// The scroll view the browser is embedded in. Geometry and visibility are
/// applied to it; retained for the browser's lifetime.
@property(nonatomic, retain) NSScrollView *scrollView;
/// The last node index this target reported, so a re-pick of the already-
/// selected node stays silent; -1 when nothing has been reported.
@property(nonatomic) jint lastReportedIndex;
@end

// Report the node currently selected in `browser` through the dedupe gate.
// The handle is passed explicitly (rather than read off the target) so the
// target's handle stays a private ivar. Declared here so the action target
// (defined below) can call it; the definition follows the selected-index
// helper.
static void osui_browser_report_selection(jlong handle, OsuiBrowserTarget *target,
    NSBrowser *browser);

@implementation OsuiBrowserTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _labels = [@[] retain];
    _parents = [@[] retain];
    _models = [@[] retain];
    _roots = [@[] retain];
    _lastReportedIndex = -1;
  }
  return self;
}

// Releases what the target owns: the node labels, the parent indices, the
// stable item objects and the enclosing scroll view. The disposal module
// releases the target when the browser is disposed; the scroll view — what
// the parent actually holds — goes with it.
- (void)dealloc {
  [_labels release];
  [_parents release];
  [_models release];
  [_roots release];
  [_scrollView release];
  [super dealloc];
}

// --- data source: the columns are derived from the parent indices -----------
// The root level holds every node whose parent is -1; a node's children are
// every node whose parent is that node's flat index.
- (NSInteger)browser:(NSBrowser *)browser numberOfChildrenOfItem:(id)item {
  (void)browser;
  if (item == nil) return (NSInteger)self.roots.count;
  NSInteger p = [(NSNumber *)item integerValue];
  NSInteger count = 0;
  for (NSNumber *pi in self.parents) {
    if ([pi integerValue] == p) count++;
  }
  return count;
}

- (id)browser:(NSBrowser *)browser child:(NSInteger)index ofItem:(id)item {
  (void)browser;
  if (item == nil) {
    if (index < 0 || index >= (NSInteger)self.roots.count) return nil;
    return self.roots[(NSUInteger)index];
  }
  NSInteger p = [(NSNumber *)item integerValue];
  NSInteger seen = 0;
  for (NSInteger i = 0; i < (NSInteger)self.parents.count; i++) {
    if ([self.parents[i] integerValue] == p) {
      if (seen == index) return self.models[(NSUInteger)i];
      seen++;
    }
  }
  return nil;
}

// A node is a leaf exactly when no other node names it as its parent, so
// picking it opens no further column.
- (BOOL)browser:(NSBrowser *)browser isLeafItem:(id)item {
  (void)browser;
  if (item == nil) return YES;
  NSInteger p = [(NSNumber *)item integerValue];
  for (NSNumber *pi in self.parents) {
    if ([pi integerValue] == p) return NO;
  }
  return YES;
}

// The cell renders the node's label; an unknown item renders blank.
- (id)browser:(NSBrowser *)browser objectValueForItem:(id)item {
  (void)browser;
  if (item == nil) return @"";
  NSInteger i = [(NSNumber *)item integerValue];
  if (i < 0 || i >= (NSInteger)self.labels.count) return @"";
  return self.labels[(NSUInteger)i];
}

// --- target: the user picked a node -----------------------------------------
// AppKit sends this through the control's action when the user picks, after
// the selection has settled. The flat index is read off the selected item and
// reported through the dedupe gate.
- (void)browserAction:(NSBrowser *)sender {
  if ((jlong)(intptr_t)sender != self->handle) return;
  @autoreleasepool {
    osui_browser_report_selection(self->handle, self, sender);
  }
}

@end

// The flat index of the node currently selected in `browser`, or -1 when
// nothing is selected. The selection is the deepest one: the item at the
// selected column's selected row. The selected item is the stable NSNumber the
// data source handed out, so its integer value IS the node's flat index.
static jint osui_browser_selected_flat_index(NSBrowser *browser) {
  NSInteger col = [browser selectedColumn];
  if (col < 0) return -1;
  NSInteger row = [browser selectedRowInColumn:col];
  if (row < 0) return -1;
  id item = [browser itemAtRow:row inColumn:col];
  if (![item isKindOfClass:[NSNumber class]]) return -1;
  return (jint)[(NSNumber *)item integerValue];
}

// Report the node currently selected in `browser`, unless it is the node the
// target last reported (a re-pick of the already-selected node stays silent).
// Called from the action (a user pick) and from the simulate helper. The
// handle is passed in so the target's handle ivar stays private.
static void osui_browser_report_selection(jlong handle, OsuiBrowserTarget *target,
    NSBrowser *browser) {
  jint index = osui_browser_selected_flat_index(browser);
  if (index == target.lastReportedIndex) return;
  target.lastReportedIndex = index;
  osui_fire_selection(handle, index);
}

// The row `index` occupies among the nodes sharing its parent (its position in
// the column that shows its parent's children), or -1 when there is none.
static NSInteger osui_browser_sibling_index(NSArray<NSNumber *> *parents, NSInteger index) {
  if (index < 0 || index >= (NSInteger)parents.count) return -1;
  NSInteger p = [parents[(NSUInteger)index] integerValue];
  NSInteger seen = 0;
  for (NSInteger i = 0; i < (NSInteger)parents.count; i++) {
    if ([parents[i] integerValue] == p) {
      if (i == index) return seen;
      seen++;
    }
  }
  return -1;
}

// Select the node at flat index `index`, revealing it the way the browser does:
// the ancestor chain is walked from the node up to the root, then each ancestor
// is selected from the root down, which loads each column in turn and leaves
// the node selected in its own column. The walk is capped at the node count so
// a malformed (cyclic) parent array cannot loop forever.
static void osui_browser_select_node(NSBrowser *browser, NSArray<NSNumber *> *parents,
    NSArray<NSNumber *> *models, NSInteger index) {
  (void)models;
  if (index < 0 || index >= (NSInteger)parents.count) return;
  // Collect the ancestor chain from the node up to the root (as flat indices);
  // chain[0] is the node itself and chain[count-1] is the root.
  NSMutableArray<NSNumber *> *chain = [NSMutableArray array];
  NSInteger cur = index;
  NSInteger guard = 0;
  while (cur >= 0 && cur < (NSInteger)parents.count && guard < (NSInteger)parents.count) {
    [chain addObject:[NSNumber numberWithInt:(int)cur]];
    cur = [parents[(NSUInteger)cur] integerValue];
    guard++;
  }
  // Select from the root down: the node sits in its own column (the chain's
  // length minus one) and each ancestor in the column above it.
  NSInteger depth = (NSInteger)chain.count - 1;
  for (NSInteger col = 0; col <= depth; col++) {
    NSInteger nodeIndex = [chain[(NSUInteger)(depth - col)] intValue];
    NSInteger row = osui_browser_sibling_index(parents, nodeIndex);
    if (row >= 0) {
      [browser selectRow:row inColumn:col];
    }
  }
}

// The target for the browser with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always
// the case inside an osui_on_main block.
static OsuiBrowserTarget *osui_browser_target(jlong handle) {
  if (!g_browserTargets) return NULL;
  OsuiBrowserTarget *t = g_browserTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiBrowserTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Browser JNI functions
// ---------------------------------------------------------------------------
// The browser is created empty and the nodes are replaced right after creation,
// which is also how a later change arrives.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nBrowserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSBrowser *browser = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      browser = [[NSBrowser alloc] initWithFrame:frame];

      OsuiBrowserTarget *target =
          [[OsuiBrowserTarget alloc] initWithHandle:(jlong)(intptr_t)browser];
      // The target is both the data source (the item-based delegate methods)
      // and the action target (a user pick arrives through browserAction:).
      [browser setDelegate:target];
      [browser setTarget:target];
      [browser setAction:@selector(browserAction:)];

      // The scroll view is the widget the user sees: a bezel border. The
      // browser brings its own column scrollers. Geometry and visibility are
      // applied to the scroll view.
      NSScrollView *scroll = [[NSScrollView alloc] initWithFrame:frame];
      [scroll setDocumentView:browser];
      [scroll setBorderType:NSBezelBorder];
      target.scrollView = scroll;

      if (!g_browserTargets) g_browserTargets = [[NSMutableDictionary alloc] init];
      g_browserTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)browser]] = target;

      osui_attach_view(parentView, scroll);
    }
  });
  return (jlong)(intptr_t)browser;
}

// Replaces the whole tree. `labels` and `parents` are parallel java.lang
// arrays — one label and one parent index per node. The Java arrays are
// converted to immutable NSArrays on this thread (the JNI env belongs to it),
// then handed to the browser on the main thread. A replaced browser reloads
// from the new data (every node collapsed back to the root level) and starts
// with nothing selected; the dedupe memory is reset with it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetNodes(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray labels, jintArray parents) {
  (void)thiz;
  osui_store_vm(env);
  NSBrowser *browser = (NSBrowser *)(intptr_t)handle;
  if (!browser) return;

  jsize count = labels ? (*env)->GetArrayLength(env, labels) : 0;
  jsize parentCount = parents ? (*env)->GetArrayLength(env, parents) : 0;
  jint *parentBuf = NULL;
  if (parents && parentCount > 0) {
    parentBuf = (*env)->GetIntArrayElements(env, parents, NULL);
  }

  NSMutableArray *tmpLabels = [NSMutableArray array];
  NSMutableArray<NSNumber *> *tmpParents = [NSMutableArray array];
  NSMutableArray<NSNumber *> *tmpModels = [NSMutableArray array];
  NSMutableArray<NSNumber *> *tmpRoots = [NSMutableArray array];
  for (jsize i = 0; i < count; i++) {
    jstring element = (jstring)(*env)->GetObjectArrayElement(env, labels, i);
    [tmpLabels addObject:osui_nsstring(env, element, "")];
    if (element) (*env)->DeleteLocalRef(env, element);
    jint p = (parentBuf && i < parentCount) ? parentBuf[i] : -1;
    NSNumber *parent = [NSNumber numberWithInt:(int)p];
    NSNumber *model = [NSNumber numberWithInt:(int)i];
    [tmpParents addObject:parent];
    [tmpModels addObject:model];
    if (p < 0) [tmpRoots addObject:model];
  }
  if (parentBuf) (*env)->ReleaseIntArrayElements(env, parents, parentBuf, JNI_ABORT);

  NSArray<NSString *> *nsLabels = [[NSArray alloc] initWithArray:tmpLabels];   // retained; we own it
  NSArray<NSNumber *> *nsParents = [[NSArray alloc] initWithArray:tmpParents];
  NSArray<NSNumber *> *nsModels = [[NSArray alloc] initWithArray:tmpModels];
  NSArray<NSNumber *> *nsRoots = [[NSArray alloc] initWithArray:tmpRoots];

  osui_on_main(^{
    @autoreleasepool {
      OsuiBrowserTarget *target = osui_browser_target(handle);
      if (!target) return;
      target.labels = nsLabels;
      target.parents = nsParents;
      target.models = nsModels;
      target.roots = nsRoots;
      [browser loadColumnZero];
      target.lastReportedIndex = -1;   // a replaced browser starts unselected
    }
  });

  [nsLabels release];   // balance the allocs above
  [nsParents release];
  [nsModels release];
  [nsRoots release];
}

// Returns the current node labels as a java.lang.String[]. The values are read
// on the main thread (AppKit is not thread-safe) one at a time and converted
// here.
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nBrowserGetLabels(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block NSArray<NSString *> *labels = nil;
  osui_on_main(^{
    OsuiBrowserTarget *target = osui_browser_target(handle);
    if (target) labels = target.labels;
  });

  jsize count = labels ? (jsize)[labels count] : 0;
  jclass stringClass = (*env)->FindClass(env, "java/lang/String");
  jobjectArray result = (*env)->NewObjectArray(env, count, stringClass, NULL);
  for (jsize i = 0; i < count; i++) {
    __block NSString *element = nil;
    if (labels) {
      osui_on_main(^{ element = [labels objectAtIndex:i]; });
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

// Returns the current parent indices as a int[], parallel to the labels.
JNIEXPORT jintArray JNICALL Java_osui_macos_JniBridge_nBrowserGetParents(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block NSArray<NSNumber *> *parents = nil;
  osui_on_main(^{
    OsuiBrowserTarget *target = osui_browser_target(handle);
    if (target) parents = target.parents;
  });

  jsize count = parents ? (jsize)[parents count] : 0;
  jintArray result = (*env)->NewIntArray(env, count);
  if (result && count > 0) {
    jint *buf = (jint *)malloc((size_t)count * sizeof(jint));
    if (buf) {
      for (jsize i = 0; i < count; i++) {
        __block NSNumber *element = nil;
        osui_on_main(^{ element = [parents objectAtIndex:i]; });
        buf[i] = element ? (jint)[element intValue] : -1;
      }
      (*env)->SetIntArrayRegion(env, result, 0, count, buf);
      free(buf);
    }
  }
  return result;
}

// Selects a node without firing an event: the ancestor chain is revealed (the
// columns load as each ancestor is selected) and the node is selected in its
// own column. The dedupe memory is kept in step, so a later re-pick of the
// same node stays silent. An out-of-range index is ignored.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSBrowser *browser = (NSBrowser *)(intptr_t)handle;
  if (!browser) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiBrowserTarget *target = osui_browser_target(handle);
      if (!target) return;
      if (index < 0 || index >= (NSInteger)target.models.count) return;
      osui_browser_select_node(browser, target.parents, target.models, index);
      target.lastReportedIndex = osui_browser_selected_flat_index(browser);
    }
  });
}

// The selected node's flat index, read off the selected item (the deepest
// selection), so the index is stable whether or not the node is nested.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nBrowserGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSBrowser *browser = (NSBrowser *)(intptr_t)handle;
  if (!browser) return -1;
  __block jint index = -1;
  osui_on_main(^{
    index = osui_browser_selected_flat_index(browser);
  });
  return index;
}

// The browser is an NSControl, so it carries its own enabled switch — unlike
// the panels and the other layout containers, which have none.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return;
  osui_on_main(^{
    [control setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nBrowserIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [control isEnabled]; });
  return (jboolean)e;
}

// Visibility is applied to the scroll view: it is the widget on screen, so
// hiding it hides the bezel, the columns and the nodes together.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  osui_on_main(^{
    @autoreleasepool {
      OsuiBrowserTarget *target = osui_browser_target(handle);
      if (target && target.scrollView) {
        [target.scrollView setHidden:!(BOOL)visible];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nBrowserIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block BOOL hidden = YES;
  osui_on_main(^{
    OsuiBrowserTarget *target = osui_browser_target(handle);
    hidden = (target && target.scrollView) ? [target.scrollView isHidden] : YES;
  });
  return (jboolean)!hidden;
}

// Geometry is applied to the scroll view. The browser brings its own column
// scrollers, so a deep hierarchy scrolls horizontally without being stretched.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSBrowser *browser = (NSBrowser *)(intptr_t)handle;
  if (!browser) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiBrowserTarget *target = osui_browser_target(handle);
      if (target && target.scrollView) {
        [target.scrollView setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
      }
    }
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  osui_on_main(^{
    OsuiBrowserTarget *target = osui_browser_target(handle);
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
// Browser: Scala selection callback registration
// ---------------------------------------------------------------------------
// Shares the combo box's registration table and SelectionCallback contract: a
// browser reports the same SelectionChangeEvent (the newly selected node), so
// it routes through the same dispatch as the combo box, the list box, the table
// and the tree. At most one registration per native handle; a NULL callback
// removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetSelectionChangedCallback(JNIEnv *env,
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
// Test helper: select a node as if the user picked it from the browser.
//
// This drives the browser's real selection path (`selectRow:inColumn:`), which
// reveals the node's ancestors and settles the selection, and then reports
// through the same dedupe gate a user pick reaches — so the selection state and
// the callback dispatch are genuinely exercised rather than bypassed. AppKit
// posts no action for a programmatic selection, so the report is raised here
// (a user pick arrives through browserAction: instead). Unlike the combo box the
// whole path is synchronous, so the caller observes the event before this
// function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateBrowserSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSBrowser *browser = (NSBrowser *)(intptr_t)handle;
  if (!browser) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiBrowserTarget *target = osui_browser_target(handle);
      if (!target) return;
      if (index >= 0 && index < (NSInteger)target.models.count) {
        osui_browser_select_node(browser, target.parents, target.models, index);
        osui_browser_report_selection(handle, target, browser);
      }
    }
  });
}