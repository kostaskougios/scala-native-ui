// Tree view — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

enum {
  OsuiVerticalAlignmentTop = 0,
  OsuiVerticalAlignmentCenter = 1,
  OsuiVerticalAlignmentBottom = 2
};

// The flat index of the node currently selected in `tree`, or -1 when nothing
// is selected. Declared here so the delegate (defined below) can call it; the
// definition follows the target implementation.
static jint osui_tree_selected_flat_index(NSOutlineView *tree);

// ---------------------------------------------------------------------------
// Tree view (hierarchical NSOutlineView)
//
// The tree is the table's foundation given a hierarchy: an NSOutlineView in
// the same bezel-bordered scroll view, served by the same target-as-data-
// source-and-delegate shape. The data the outline view asks for — the node
// icons and labels — renders through a view-based cell
// (`outlineView:viewForTableColumn:item:`), not the value-binding data source,
// so the cell is not editable and a double-click reaches the activation path
// instead of starting a rename.
//
// The data model is a FLAT list of nodes, each with a label and the flat index
// of its parent (`-1` marks a root). The outline view's hierarchy is derived
// from those two parallel arrays: `numberOfChildrenOfItem:` counts the nodes
// whose parent is the given item, and `child:ofItem:` picks the index-th of
// them. Every node is represented by a stable `NSNumber` item created once per
// `setNodes` and keyed by its flat index, so the outline view can track each
// node's expand/collapse and selection state across reloads (verified with a
// standalone probe: the items round-trip, a collapsed child is not a visible
// row, and a re-pick of the already-selected node is not reported).
//
// Expand / collapse is the outline view's own state: `isItemExpanded:` reads
// it and `expandItem:` / `collapseItem:` move it, so the target stores no
// expansion state of its own. A freshly replaced tree starts with every node
// collapsed (the new items have never been expanded) and nothing selected.
//
// Selection follows the table exactly: the delegate stays silent while the
// bridge makes a programmatic change (the `suppressEvent` flag), AppKit has
// settled `selectedRow` before the notification is posted, and the reported
// index is the selected node's FLAT index (read back off the selected item),
// not its display row — so the index is stable whether or not the node is
// nested inside a collapsed branch. A node that is not currently a visible row
// (a child hidden inside a collapsed ancestor) has no display row and cannot
// be selected; an out-of-range or hidden index is ignored.
//
// Lifetime: the target is created with alloc/init and held by the module's
// tree-target dictionary for the tree's whole life (this module is compiled
// without ARC; the dispose module releases it). The tree holds its data source,
// delegate and action `target` as weak `assign` references, so the
// dictionary-retained target is what keeps them alive and the doubleAction
// valid.
// ---------------------------------------------------------------------------

// The cell the outline view draws per row: an NSImageView (the node's icon)
// and an NSTextField (the label). The cell is view-based rather than the
// value-binding data source on purpose — a value-bound NSTextFieldCell is
// editable by default, so a double-click started a rename (and reverted when
// the user typed nothing) instead of opening the node. A view-based cell is
// not editable, so the double-click reaches the activation path instead.
@interface OsuiTreeCell : NSView
@property(nonatomic, retain) NSImageView *imageView;
@property(nonatomic, retain) NSTextField *labelField;
@property(nonatomic) jint labelVerticalAlignment;
@end

@implementation OsuiTreeCell

- (instancetype)init {
  self = [super init];
  if (self) {
    _imageView = [[NSImageView alloc] init];
    [_imageView setImageScaling:NSImageScaleProportionallyUpOrDown];
    [_imageView setAutoresizingMask:NSViewWidthSizable | NSViewHeightSizable];
    [self addSubview:_imageView];

    _labelField = [[NSTextField alloc] init];
    _labelVerticalAlignment = OsuiVerticalAlignmentCenter;
    [_labelField setEditable:NO];
    [_labelField setSelectable:NO];
    [_labelField setDrawsBackground:NO];
    [_labelField setBordered:NO];
    [_labelField setBezeled:NO];
    [_labelField setFont:[NSFont systemFontOfSize:13.0]];
    // The label's colour must adapt to the surface: an `NSTextField` built in
    // code without a colour keeps the toolkit's fixed default, which is a dark
    // glyph that disappears on a dark-mode row. `labelColor` is the semantic
    // label colour — dark in light mode, light in dark mode.
    [_labelField setTextColor:[NSColor labelColor]];
    [_labelField setAutoresizingMask:NSViewWidthSizable | NSViewHeightSizable];
    [self addSubview:_labelField];
  }
  return self;
}

- (void)layout {
  [super layout];
  CGFloat h = self.bounds.size.height;
  CGFloat w = self.bounds.size.width;
  CGFloat labelHeight = ceil(_labelField.font.ascender - _labelField.font.descender +
      _labelField.font.leading);
  labelHeight = MIN(h, labelHeight);
  CGFloat labelY = (h - labelHeight) / 2.0;
  if (_labelVerticalAlignment == OsuiVerticalAlignmentTop) {
    labelY = self.isFlipped ? 0.0 : h - labelHeight;
  } else if (_labelVerticalAlignment == OsuiVerticalAlignmentBottom) {
    labelY = self.isFlipped ? h - labelHeight : 0.0;
  }
  [_imageView setFrame:NSMakeRect(4.0, (h - 18.0) / 2.0, 18.0, 18.0)];
  [_labelField setFrame:NSMakeRect(
      28.0, labelY, MAX(w - 30.0, 10.0), labelHeight
  )];
}

- (void)dealloc {
  [_imageView release];
  [_labelField release];
  [super dealloc];
}
@end

@interface OsuiTreeTarget : NSObject <NSOutlineViewDataSource, NSOutlineViewDelegate>
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The doubleAction handler AppKit sends to the target on a double-click. It
/// reads the clicked row's item and fires the activation.
- (void)osuiTreeDoubleClicked:(id)sender;
/// Fire the activation for `item` (a stable NSNumber whose integer value is the
/// node's flat index). Shared by the double-click handler and the test helper.
- (void)osuiActivateItem:(id)item;

/// The node labels, in flat order; the view-based cell renders one.
@property(nonatomic, retain) NSArray<NSString *> *labels;
/// The parent of each node, parallel to `labels`; `-1` marks a root.
@property(nonatomic, retain) NSArray<NSNumber *> *parents;
/// The system symbol name of each node's icon, parallel to `labels`; "" for none.
@property(nonatomic, retain) NSArray<NSString *> *icons;
/// The stable outline-view items, one per node, keyed by the node's flat index.
@property(nonatomic, retain) NSArray<NSNumber *> *models;
/// The subset of `models` whose parent is `-1` — the root level.
@property(nonatomic, retain) NSArray<NSNumber *> *roots;
/// The scroll view the tree is embedded in. Geometry and visibility are
/// applied to it; retained for the tree's lifetime.
@property(nonatomic, retain) NSScrollView *scrollView;
/// Vertical placement of each node label, as a VerticalAlignment jniValue.
@property(nonatomic) jint labelVerticalAlignment;
/// Set while the bridge makes a programmatic selection, so the delegate stays
/// silent for it.
@property(nonatomic) BOOL suppressEvent;
@end

@implementation OsuiTreeTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _labels = [@[] retain];
    _parents = [@[] retain];
    _icons = [@[] retain];
    _models = [@[] retain];
    _roots = [@[] retain];
    _labelVerticalAlignment = OsuiVerticalAlignmentCenter;
    _suppressEvent = NO;
  }
  return self;
}

// Releases what the target owns: the node labels, the parent indices, the
// stable item objects and the enclosing scroll view. The disposal module
// releases the target when the tree is disposed; the scroll view — what the
// parent actually holds — goes with it.
- (void)dealloc {
  [_labels release];
  [_parents release];
  [_icons release];
  [_models release];
  [_roots release];
  [_scrollView release];
  [super dealloc];
}

// --- data source: the hierarchy is derived from the parent indices ----------
// The root level holds every node whose parent is -1; a node's children are
// every node whose parent is that node's flat index.
- (NSInteger)outlineView:(NSOutlineView *)tree numberOfChildrenOfItem:(id)item {
  (void)tree;
  if (item == nil) return (NSInteger)self.roots.count;
  NSInteger p = [(NSNumber *)item integerValue];
  NSInteger count = 0;
  for (NSNumber *pi in self.parents) {
    if ([pi integerValue] == p) count++;
  }
  return count;
}

- (id)outlineView:(NSOutlineView *)tree child:(NSInteger)index ofItem:(id)item {
  (void)tree;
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

// A node is expandable exactly when some other node names it as its parent.
- (BOOL)outlineView:(NSOutlineView *)tree isItemExpandable:(id)item {
  (void)tree;
  if (item == nil) return NO;
  NSInteger p = [(NSNumber *)item integerValue];
  for (NSNumber *pi in self.parents) {
    if ([pi integerValue] == p) return YES;
  }
  return NO;
}

// The cell renders the node's icon and label. AppKit hands the delegate the
// node's stable item (the NSNumber the data source returned), so the flat
// index is read straight off it; an unknown item renders blank.
//
// The selector is the ITEM-based one — `outlineView:viewForTableColumn:item:`
// — which is what an NSOutlineView sends. The row-based `...row:` spelling
// belongs to NSTableView and is never sent to an outline view, so a cell
// written against it is silently skipped and the row draws blank.
- (NSView *)outlineView:(NSOutlineView *)tree viewForTableColumn:(NSTableColumn *)tableColumn item:(id)item {
  (void)tableColumn;
  if (![item isKindOfClass:[NSNumber class]]) return nil;
  NSInteger i = [(NSNumber *)item integerValue];
  if (i < 0 || i >= (NSInteger)self.labels.count) return nil;

  OsuiTreeCell *cell = [tree makeViewWithIdentifier:@"osui-tree-cell" owner:nil];
  if (!cell) {
    cell = [[[OsuiTreeCell alloc] init] autorelease];
    [cell setIdentifier:@"osui-tree-cell"];
    [cell setAutoresizingMask:NSViewWidthSizable | NSViewHeightSizable];
  }
  cell.labelVerticalAlignment = self.labelVerticalAlignment;
  [cell setNeedsLayout:YES];

  // The icon: a system symbol name, or no icon.
  NSString *icon = i < (NSInteger)self.icons.count ? self.icons[(NSUInteger)i] : nil;
  if (icon && icon.length > 0) {
    NSImage *image = [NSImage imageWithSystemSymbolName:icon accessibilityDescription:nil];
    [cell.imageView setImage:image];
    [cell.imageView setHidden:NO];
  } else {
    [cell.imageView setImage:nil];
    [cell.imageView setHidden:YES];
  }

  cell.labelField.stringValue = self.labels[(NSUInteger)i];
  return cell;
}

// --- delegate: the user picked a node ----------------------------------------
// AppKit posts this after writing the new `selectedRow`, so the flat index is
// read straight off the selected item and reported; no deferral, no value
// matching. A re-pick of the already-selected node is not reported (AppKit does
// not post the notification when the selection is unchanged).
- (void)outlineViewSelectionDidChange:(NSNotification *)note {
  if (self.suppressEvent) return;
  id object = [note object];
  if (![object isKindOfClass:[NSOutlineView class]]) return;
  NSOutlineView *tree = (NSOutlineView *)object;
  if ((jlong)(intptr_t)tree != self->handle) return;
  @autoreleasepool {
    osui_fire_selection(self->handle, osui_tree_selected_flat_index(tree));
  }
}

// --- target: the user double-clicked a node --------------------------------
// AppKit reports a double-click by sending the outline view's `doubleAction`
// selector to its `target` — there is no delegate callback for it. The handler
// reads the clicked row's item and fires the activation. Activation is
// independent of selection: the click that carries the double-click also
// selects the node (AppKit does that as part of the press), and that selection
// is reported through the ordinary selection path — a listener sees both
// events, exactly as it would for a real double-click.
- (void)osuiTreeDoubleClicked:(id)sender {
  NSOutlineView *tree = (NSOutlineView *)sender;
  if (![tree isKindOfClass:[NSOutlineView class]]) return;
  NSInteger row = [tree clickedRow];
  if (row < 0) return;
  [self osuiActivateItem:[tree itemAtRow:row]];
}

// Fire the activation for `item`: the stable NSNumber's integer value is the
// node's flat index. Shared by the double-click handler and the test helper so
// both drive the very same dispatch.
- (void)osuiActivateItem:(id)item {
  if (![item isKindOfClass:[NSNumber class]]) return;
  osui_fire_activation(self->handle, (jint)[(NSNumber *)item integerValue]);
}

@end

// The flat index of the node currently selected in `tree`, or -1 when nothing
// is selected. The selected item is the stable NSNumber the data source handed
// out, so its integer value IS the node's flat index (not its display row).
static jint osui_tree_selected_flat_index(NSOutlineView *tree) {
  NSInteger row = [tree selectedRow];
  if (row < 0) return -1;
  id item = [tree itemAtRow:row];
  if (![item isKindOfClass:[NSNumber class]]) return -1;
  return (jint)[(NSNumber *)item integerValue];
}

// The target for the tree with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always
// the case inside an osui_on_main block.
static OsuiTreeTarget *osui_tree_target(jlong handle) {
  if (!g_treeTargets) return NULL;
  OsuiTreeTarget *t = g_treeTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiTreeTarget class]] ? t : NULL;
}

// Size the single column to fit its longest label: the longest string scaled
// by the system font's average character width and clamped to a readable
// range. The tree exposes no column-sizing knobs; the column is sized this way
// whenever the nodes are replaced.
static void osui_tree_refit(NSTableView *tree, NSArray<NSString *> *labels) {
  NSArray<NSTableColumn *> *cols = [tree tableColumns];
  if (cols.count == 0) return;
  NSUInteger longest = 0;
  for (NSString *label in labels) {
    NSUInteger len = [label length];
    if (len > longest) longest = len;
  }
  CGFloat width = 9.0 * (CGFloat)longest + 20.0;
  if (width < 60.0) width = 60.0;
  if (width > 300.0) width = 300.0;
  [cols[(NSUInteger)0] setWidth:width];
}

// ---------------------------------------------------------------------------
// Tree JNI functions
// ---------------------------------------------------------------------------
// The tree is created empty and the nodes are replaced right after creation,
// which is also how a later change arrives.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTreeCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSOutlineView *tree = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      tree = [[NSOutlineView alloc] initWithFrame:frame];
      [tree setRowHeight:24.0];

      OsuiTreeTarget *target =
          [[OsuiTreeTarget alloc] initWithHandle:(jlong)(intptr_t)tree];
      [tree setDataSource:target];
      [tree setDelegate:target];
      // The double-click activation: AppKit sends the `doubleAction` selector
      // to the `target` (there is no delegate callback for double-clicks).
      [tree setTarget:target];
      [tree setDoubleAction:@selector(osuiTreeDoubleClicked:)];

      // A single column renders the node labels. The header view is removed —
      // a tree is a single column of nodes with disclosure triangles, like the
      // list box, not a titled grid like the table.
      NSTableColumn *col = [[NSTableColumn alloc] initWithIdentifier:@"osui-tree-cell"];
      [tree addTableColumn:col];
      [tree setHeaderView:nil];

      // The scroll view is the widget the user sees: a bezel border plus a
      // vertical scroller for tall trees and a horizontal one for wide labels.
      // Geometry and visibility are applied to it.
      NSScrollView *scroll = [[NSScrollView alloc] initWithFrame:frame];
      [scroll setDocumentView:tree];
      [scroll setHasVerticalScroller:YES];
      [scroll setHasHorizontalScroller:YES];
      [scroll setBorderType:NSBezelBorder];
      target.scrollView = scroll;

      if (!g_treeTargets) g_treeTargets = [[NSMutableDictionary alloc] init];
      g_treeTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)tree]] = target;

      osui_attach_view(parentView, scroll);
    }
  });
  return (jlong)(intptr_t)tree;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetVerticalAlignment(JNIEnv *env,
    jobject thiz, jlong handle, jint alignment) {
  (void)env;
  (void)thiz;
  if (alignment < OsuiVerticalAlignmentTop || alignment > OsuiVerticalAlignmentBottom) {
    alignment = OsuiVerticalAlignmentCenter;
  }
  NSOutlineView *tree = (NSOutlineView *)(intptr_t)handle;
  if (!tree) return;
  osui_on_main(^{
    OsuiTreeTarget *target = osui_tree_target(handle);
    if (!target) return;
    target.labelVerticalAlignment = alignment;
    for (NSInteger row = 0; row < tree.numberOfRows; row++) {
      NSView *view = [tree viewAtColumn:0 row:row makeIfNecessary:NO];
      if (![view isKindOfClass:[OsuiTreeCell class]]) continue;
      OsuiTreeCell *cell = (OsuiTreeCell *)view;
      cell.labelVerticalAlignment = alignment;
      [cell setNeedsLayout:YES];
      [cell layoutSubtreeIfNeeded];
    }
    [tree setNeedsDisplay:YES];
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nTreeGetVerticalAlignment(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block jint alignment = OsuiVerticalAlignmentCenter;
  osui_on_main(^{
    OsuiTreeTarget *target = osui_tree_target(handle);
    if (target) alignment = target.labelVerticalAlignment;
  });
  return alignment;
}

// Replaces the whole tree. `labels` and `parents` are parallel java.lang
// arrays — one label and one parent index per node. The Java arrays are
// converted to immutable NSArrays on this thread (the JNI env belongs to it),
// then handed to the tree on the main thread. A replaced tree starts with every
// node collapsed (the fresh items have never been expanded) and nothing
// selected; reloadData keeps an in-range selection by itself, so the function
// deselects explicitly (silently) after the reload.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetNodes(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray labels, jintArray parents, jobjectArray icons) {
  (void)thiz;
  osui_store_vm(env);
  NSOutlineView *tree = (NSOutlineView *)(intptr_t)handle;
  if (!tree) return;

  jsize count = labels ? (*env)->GetArrayLength(env, labels) : 0;
  jsize parentCount = parents ? (*env)->GetArrayLength(env, parents) : 0;
  jsize iconCount = icons ? (*env)->GetArrayLength(env, icons) : 0;
  jint *parentBuf = NULL;
  if (parents && parentCount > 0) {
    parentBuf = (*env)->GetIntArrayElements(env, parents, NULL);
  }

  NSMutableArray *tmpLabels = [NSMutableArray array];
  NSMutableArray<NSNumber *> *tmpParents = [NSMutableArray array];
  NSMutableArray<NSString *> *tmpIcons = [NSMutableArray array];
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
    jstring iconElement = (icons && i < iconCount)
        ? (jstring)(*env)->GetObjectArrayElement(env, icons, i) : nil;
    [tmpIcons addObject:osui_nsstring(env, iconElement, "")];
    if (iconElement) (*env)->DeleteLocalRef(env, iconElement);
  }
  if (parentBuf) (*env)->ReleaseIntArrayElements(env, parents, parentBuf, JNI_ABORT);

  NSArray<NSString *> *nsLabels = [[NSArray alloc] initWithArray:tmpLabels];   // retained; we own it
  NSArray<NSNumber *> *nsParents = [[NSArray alloc] initWithArray:tmpParents];
  NSArray<NSString *> *nsIcons = [[NSArray alloc] initWithArray:tmpIcons];
  NSArray<NSNumber *> *nsModels = [[NSArray alloc] initWithArray:tmpModels];
  NSArray<NSNumber *> *nsRoots = [[NSArray alloc] initWithArray:tmpRoots];

  osui_on_main(^{
    @autoreleasepool {
      OsuiTreeTarget *target = osui_tree_target(handle);
      if (!target) return;
      target.labels = nsLabels;
      target.parents = nsParents;
      target.icons = nsIcons;
      target.models = nsModels;
      target.roots = nsRoots;
      [tree reloadData];
      osui_tree_refit(tree, target.labels);
      if ([tree selectedRow] >= 0) {
        target.suppressEvent = YES;
        [tree deselectAll:nil];
        target.suppressEvent = NO;
      }
    }
  });

  [nsLabels release];   // balance the allocs above
  [nsParents release];
  [nsIcons release];
  [nsModels release];
  [nsRoots release];
}

// Returns the current node labels as a java.lang.String[]. The values are read
// on the main thread (AppKit is not thread-safe) one at a time and converted
// here.
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nTreeGetLabels(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block NSArray<NSString *> *labels = nil;
  osui_on_main(^{
    OsuiTreeTarget *target = osui_tree_target(handle);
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
JNIEXPORT jintArray JNICALL Java_osui_macos_JniBridge_nTreeGetParents(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block NSArray<NSNumber *> *parents = nil;
  osui_on_main(^{
    OsuiTreeTarget *target = osui_tree_target(handle);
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

// Returns the current icon system-symbol names as a java.lang.String[],
// parallel to the labels. The values are read on the main thread one at a time
// and converted here.
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nTreeGetIcons(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block NSArray<NSString *> *icons = nil;
  osui_on_main(^{
    OsuiTreeTarget *target = osui_tree_target(handle);
    if (target) icons = target.icons;
  });

  jsize count = icons ? (jsize)[icons count] : 0;
  jclass stringClass = (*env)->FindClass(env, "java/lang/String");
  jobjectArray result = (*env)->NewObjectArray(env, count, stringClass, NULL);
  for (jsize i = 0; i < count; i++) {
    __block NSString *element = nil;
    if (icons) {
      osui_on_main(^{ element = [icons objectAtIndex:i]; });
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

// Whether the node at `index` is expanded. The expansion state is the outline
// view's own, read straight off it; an out-of-range index is not expanded.
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTreeIsExpanded(JNIEnv *env,
    jobject thiz, jlong handle, jint index) {
  (void)env;
  (void)thiz;
  NSOutlineView *tree = (NSOutlineView *)(intptr_t)handle;
  if (!tree) return JNI_FALSE;
  __block BOOL expanded = JNI_FALSE;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTreeTarget *target = osui_tree_target(handle);
      if (target && index >= 0 && index < (NSInteger)target.models.count) {
        expanded = [tree isItemExpanded:target.models[(NSUInteger)index]];
      }
    }
  });
  return (jboolean)expanded;
}

// Expands or collapses the node at `index`, moving the outline view's own
// expansion state. An out-of-range index is ignored. Expansion is not a
// selection, so no event is involved (and none is suppressed).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetExpanded(JNIEnv *env, jobject thiz,
    jlong handle, jint index, jboolean expanded) {
  (void)thiz;
  osui_store_vm(env);
  NSOutlineView *tree = (NSOutlineView *)(intptr_t)handle;
  if (!tree) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTreeTarget *target = osui_tree_target(handle);
      if (!target) return;
      if (index < 0 || index >= (NSInteger)target.models.count) return;
      id model = target.models[(NSUInteger)index];
      if ((BOOL)expanded) {
        [tree expandItem:model];
      } else {
        [tree collapseItem:model];
      }
    }
  });
}

// Selects a node without firing an event: the delegate consults the
// `suppressEvent` flag, so a programmatic write stays silent. The node is
// selected by its display row; a node that is not currently a visible row (a
// child hidden inside a collapsed ancestor, or an out-of-range index) has no
// display row and the write is ignored, matching the list box and the table.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSOutlineView *tree = (NSOutlineView *)(intptr_t)handle;
  if (!tree) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTreeTarget *target = osui_tree_target(handle);
      if (!target) return;
      if (index < 0 || index >= (NSInteger)target.models.count) return;
      NSInteger row = [tree rowForItem:target.models[(NSUInteger)index]];
      if (row < 0) return;   // hidden inside a collapsed branch: ignored
      target.suppressEvent = YES;
      [tree selectRowIndexes:[NSIndexSet indexSetWithIndex:row]
           byExtendingSelection:NO];
      target.suppressEvent = NO;
    }
  });
}

// The selected node's flat index, read off the selected item (not its display
// row), so the index is stable whether or not the node is nested.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nTreeGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSOutlineView *tree = (NSOutlineView *)(intptr_t)handle;
  if (!tree) return -1;
  __block jint index = -1;
  osui_on_main(^{
    index = osui_tree_selected_flat_index(tree);
  });
  return index;
}

// The tree is an NSControl, so it carries its own enabled switch — unlike the
// panels and the other layout containers, which have none.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;
  osui_on_main(^{
    [table setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTreeIsEnabled(JNIEnv *env,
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
// hiding it hides the bezel, the scrollers and the nodes together.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTreeTarget *target = osui_tree_target(handle);
      if (target && target.scrollView) {
        [target.scrollView setHidden:!(BOOL)visible];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTreeIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block BOOL hidden = YES;
  osui_on_main(^{
    OsuiTreeTarget *target = osui_tree_target(handle);
    hidden = (target && target.scrollView) ? [target.scrollView isHidden] : YES;
  });
  return (jboolean)!hidden;
}

// Geometry is applied to the scroll view. Like the table, the column keeps its
// own width: a tree's column is sized to its content, and labels wider than the
// frame scroll horizontally instead of being stretched.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSOutlineView *tree = (NSOutlineView *)(intptr_t)handle;
  if (!tree) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTreeTarget *target = osui_tree_target(handle);
      if (target && target.scrollView) {
        [target.scrollView setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
      }
    }
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  osui_on_main(^{
    OsuiTreeTarget *target = osui_tree_target(handle);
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
// Tree: Scala selection callback registration
// ---------------------------------------------------------------------------
// Shares the combo box's registration table and SelectionCallback contract: a
// tree reports the same SelectionChangeEvent (the newly selected node), so it
// routes through the same dispatch as the combo box, the list box, the table
// and the segmented control. At most one registration per native handle; a
// NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetSelectionChangedCallback(JNIEnv *env,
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
// Tree: Scala activation callback registration
// ---------------------------------------------------------------------------
// A tree reports item activations (a double-click on a node) through its own
// registration table and ActivationCallback contract — activation is a distinct
// event from selection, so it does not share the selection table even though
// the shape (handle, callback) is the same. At most one registration per native
// handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetActivatedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_activationCount; i++) {
    if (g_activations[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_activations[slot].callback) (*env)->DeleteGlobalRef(env, g_activations[slot].callback);
      if (g_activations[slot].cls)      (*env)->DeleteGlobalRef(env, g_activations[slot].cls);
      if (slot != g_activationCount - 1) g_activations[slot] = g_activations[g_activationCount - 1];
      memset(&g_activations[g_activationCount - 1], 0, sizeof(OsuiActivationReg));
      g_activationCount--;
    }
  } else {
    if (slot < 0) {
      if (g_activationCount == g_activationCap) {
        int newCap = g_activationCap ? g_activationCap * 2 : 16;
        OsuiActivationReg *grown = (OsuiActivationReg *)realloc(g_activations,
            (size_t)newCap * sizeof(OsuiActivationReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_activations   = grown;
        g_activationCap = newCap;
      }
      slot = g_activationCount++;
      memset(&g_activations[slot], 0, sizeof(OsuiActivationReg));
    }
    if (g_activations[slot].callback) (*env)->DeleteGlobalRef(env, g_activations[slot].callback);
    if (g_activations[slot].cls)      (*env)->DeleteGlobalRef(env, g_activations[slot].cls);
    g_activations[slot].handle   = handle;
    g_activations[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_activations[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: select a node as if the user picked it from the tree.
//
// This drives AppKit's real selection path (`selectRowIndexes:`), which fires
// the delegate, which fires the Scala callback — so the registration and
// dispatch logic is genuinely exercised rather than bypassed. The delegate's
// `suppressEvent` flag is cleared so the event is reported, exactly as a user
// pick would be. A node that is not currently a visible row (hidden inside a
// collapsed branch, or out of range) has no display row and the pick is
// ignored. Unlike the combo box the whole path is synchronous (the tree's
// `selectedRow` is settled by the time the delegate runs), so the caller
// observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTreeSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSOutlineView *tree = (NSOutlineView *)(intptr_t)handle;
  if (!tree) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTreeTarget *target = osui_tree_target(handle);
      if (target) {
        target.suppressEvent = NO;
      }
      if (target && index >= 0 && index < (NSInteger)target.models.count) {
        NSInteger row = [tree rowForItem:target.models[(NSUInteger)index]];
        if (row >= 0) {
          [tree selectRowIndexes:[NSIndexSet indexSetWithIndex:row]
               byExtendingSelection:NO];
        }
      }
    }
  });
}

// ---------------------------------------------------------------------------
// Test helper: activate a node as if the user double-clicked it.
//
// A real double-click is reported by AppKit sending the outline view's
// `doubleAction` selector to its `target`, which cannot be synthesized reliably
// from outside: a synthetic mouse-down is not processed by a window that is not
// key (and a background test JVM cannot make its windows key — macOS refuses
// the activation). So this invokes the target's activation handler directly
// with the node's item — the very call the doubleAction handler makes once it
// has resolved the clicked row — which exercises the handler's fire dispatch
// and the registration; only AppKit's own click detection (and the clicked-row
// lookup) is bypassed. A node that is not currently a visible row (hidden
// inside a collapsed branch, or out of range) has no row to click and is
// ignored.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTreeActivate(JNIEnv *env, jobject thiz,
    jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSOutlineView *tree = (NSOutlineView *)(intptr_t)handle;
  if (!tree) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTreeTarget *target = osui_tree_target(handle);
      if (!target || index < 0 || index >= (NSInteger)target.models.count) return;
      NSInteger row = [tree rowForItem:target.models[(NSUInteger)index]];
      if (row < 0) return;   // hidden inside a collapsed branch: ignored
      [target osuiActivateItem:target.models[(NSUInteger)index]];
    }
  });
}