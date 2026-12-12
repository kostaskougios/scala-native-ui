// Table / grid — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Table / grid (multi-column NSTableView)
//
// The table is the list box's foundation generalized to several columns: the
// same NSTableView embedded in a bezel-bordered scroll view, the same target
// serving as data source AND delegate, and the same selection contract. The
// cells render through the value-binding data source (`objectValueForTable
// Column:row:`), which every column created with `initWithIdentifier:` still
// supports (verified with a standalone probe: the default data cell is an
// NSTextFieldCell, and the default header cell an NSTableHeaderCell whose
// title renders in the column header). A programmatically created table
// already carries a header view, so — unlike the list box, which removes it —
// the table simply keeps it.
//
// The target owns the column titles and the row grid. `objectValueForTable
// Column:row:` maps the column AppKit asks about back to its index by
// pointer identity against the table's own column array, and returns that
// column's cell for the row — an empty string when the row is shorter than
// the column (a ragged grid renders blanks, never a crash).
//
// Selection follows the list box exactly: the delegate stays silent while the
// bridge makes a programmatic change (the `suppressEvent` flag), AppKit has
// settled `selectedRow` before the notification is posted, and a re-pick of
// the already-selected row is not reported. Replacing the grid with
// `nTableSetRows` starts with nothing selected; replacing only the headers
// with `nTableSetColumns` keeps the selection (the rows — and their indices —
// are untouched).
//
// Column widths are a rendering detail, not part of the API: every column is
// sized at set time to a generous estimate of its longest string (the header
// title or any cell), clamped to a readable range, and content wider than the
// frame scrolls horizontally.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the table it
// serves. The table holds its data source and delegate as weak `assign`
// references, so the never-released target is what keeps them alive.
// ---------------------------------------------------------------------------

@interface OsuiTableTarget : NSObject <NSTableViewDataSource, NSTableViewDelegate>
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The column headers, in order; the header cell of each column renders one.
@property(nonatomic, retain) NSArray<NSString *> *columns;
/// The grid: one array of cell values per row. Rows may be ragged; the cells
/// render what is stored and blanks for what is not.
@property(nonatomic, retain) NSArray<NSArray<NSString *> *> *rows;
/// The scroll view the table is embedded in. Geometry and visibility are
/// applied to it; retained for the table's lifetime.
@property(nonatomic, retain) NSScrollView *scrollView;
/// Set while the bridge makes a programmatic selection, so the delegate stays
/// silent for it.
@property(nonatomic) BOOL suppressEvent;
@end

@implementation OsuiTableTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _columns = [@[] retain];
    _rows = [@[] retain];
    _suppressEvent = NO;
  }
  return self;
}

// Releases what the target owns: the column titles, the row grid and the
// enclosing scroll view. The disposal module releases the target when the
// table is disposed; the scroll view — what the parent actually holds — goes
// with it.
- (void)dealloc {
  [_columns release];
  [_rows release];
  [_scrollView release];
  [super dealloc];
}

// --- data source: the table paints one row per grid row ---------------------
- (NSInteger)numberOfRowsInTableView:(NSTableView *)tableView {
  (void)tableView;
  return (NSInteger)self.rows.count;
}

// The column AppKit asks about is one of the table's own columns, so its index
// is found by pointer identity; the cell is the grid's value for that
// (row, column), or the empty string when the grid holds none.
- (id)tableView:(NSTableView *)tableView
    objectValueForTableColumn:(NSTableColumn *)tableColumn
                          row:(NSInteger)row {
  NSInteger col = -1;
  NSArray<NSTableColumn *> *cols = [tableView tableColumns];
  for (NSInteger i = 0; i < (NSInteger)cols.count; i++) {
    if (cols[(NSUInteger)i] == tableColumn) { col = i; break; }
  }
  if (col < 0) return @"";
  NSArray<NSArray<NSString *> *> *rows = self.rows;
  if (row < 0 || row >= (NSInteger)rows.count) return @"";
  NSArray<NSString *> *cells = rows[(NSUInteger)row];
  if (col >= (NSInteger)cells.count) return @"";
  return cells[(NSUInteger)col];
}

// --- delegate: the user picked a row ----------------------------------------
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

// The target for the table with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always
// the case inside an osui_on_main block.
static OsuiTableTarget *osui_table_target(jlong handle) {
  if (!g_tableTargets) return NULL;
  OsuiTableTarget *t = g_tableTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiTableTarget class]] ? t : NULL;
}

// A generous estimate of the width column `col` needs: the longest string in
// that column — the header title or any cell — scaled by the system font's
// average character width and clamped to a readable range. The bridge exposes
// no column-sizing knobs; every column is sized this way when it is set.
static CGFloat osui_table_column_width(NSArray<NSString *> *titles,
    NSArray<NSArray<NSString *> *> *rows, NSInteger col) {
  NSUInteger longest = 0;
  if (col >= 0 && col < (NSInteger)titles.count) {
    longest = [titles[(NSUInteger)col] length];
  }
  for (NSArray<NSString *> *cells in rows) {
    if (col >= 0 && col < (NSInteger)cells.count) {
      NSUInteger len = [cells[(NSUInteger)col] length];
      if (len > longest) longest = len;
    }
  }
  CGFloat width = 9.0 * (CGFloat)longest + 20.0;
  if (width < 60.0) width = 60.0;
  if (width > 300.0) width = 300.0;
  return width;
}

// Re-size every existing column to fit its content (title + cells). Called
// after the headers or the grid are replaced, so the widths always match what
// the table is about to render.
static void osui_table_refit_columns(NSTableView *table,
    NSArray<NSString *> *titles, NSArray<NSArray<NSString *> *> *rows) {
  NSArray<NSTableColumn *> *cols = [table tableColumns];
  for (NSInteger i = 0; i < (NSInteger)cols.count; i++) {
    [cols[(NSUInteger)i] setWidth:osui_table_column_width(titles, rows, i)];
  }
}

// ---------------------------------------------------------------------------
// Table JNI functions
// ---------------------------------------------------------------------------
// The table starts with no columns: the Scala layer replaces the headers and
// the grid right after creation, which is also how a later change arrives.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTableCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSTableView *table = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      table = [[NSTableView alloc] initWithFrame:frame];
      // The default header view stays: a programmatically created table
      // already carries one (verified with a standalone probe), and it is
      // what renders the column titles.

      OsuiTableTarget *target =
          [[OsuiTableTarget alloc] initWithHandle:(jlong)(intptr_t)table];
      [table setDataSource:target];
      [table setDelegate:target];

      // The scroll view is the widget the user sees: a bezel border plus a
      // vertical scroller for tall grids and a horizontal one for wide grids.
      // Geometry and visibility are applied to it.
      NSScrollView *scroll = [[NSScrollView alloc] initWithFrame:frame];
      [scroll setDocumentView:table];
      [scroll setHasVerticalScroller:YES];
      [scroll setHasHorizontalScroller:YES];
      [scroll setBorderType:NSBezelBorder];
      target.scrollView = scroll;

      if (!g_tableTargets) g_tableTargets = [[NSMutableDictionary alloc] init];
      g_tableTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)table]] = target;

      osui_attach_view(parentView, scroll);
    }
  });
  return (jlong)(intptr_t)table;
}

// Replaces the column headers. `tableColumns` is read-only, so the documented
// route is remove-then-add: every old column goes, one new column per title
// (identifier "osui-col-<i>", its header cell carrying the title). Replacing
// the headers does not replace the grid, so the selection stays — the rebuild
// may have dropped it, so it is restored silently afterwards. The Java
// String[] is converted to an immutable NSArray on this thread (the JNI env
// belongs to it), then handed to the table on the main thread.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetColumns(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray columns) {
  (void)thiz;
  osui_store_vm(env);
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;

  NSMutableArray *tmp = [NSMutableArray array];
  jsize count = columns ? (*env)->GetArrayLength(env, columns) : 0;
  for (jsize i = 0; i < count; i++) {
    jstring element = (jstring)(*env)->GetObjectArrayElement(env, columns, i);
    [tmp addObject:osui_nsstring(env, element, "")];
    if (element) (*env)->DeleteLocalRef(env, element);
  }
  NSArray *nsTitles = [[NSArray alloc] initWithArray:tmp];   // retained; we own it

  osui_on_main(^{
    @autoreleasepool {
      OsuiTableTarget *target = osui_table_target(handle);
      if (!target) return;
      target.columns = nsTitles;

      NSInteger selected = table.selectedRow;
      // tableColumns hands back the table's own array, so it must be copied
      // before the removals mutate it — the SDK header recommends exactly
      // this ("make a copy of the array if you are going to manipulate the
      // NSTableView"), and enumerating the live array while removing from it
      // raises "collection was mutated while being enumerated".
      NSArray<NSTableColumn *> *oldColumns = [[table tableColumns] copy];
      for (NSTableColumn *old in oldColumns) {
        [table removeTableColumn:old];
      }
      for (NSInteger i = 0; i < (NSInteger)nsTitles.count; i++) {
        NSString *title = nsTitles[(NSUInteger)i];
        NSTableColumn *col = [[NSTableColumn alloc]
            initWithIdentifier:[NSString stringWithFormat:@"osui-col-%ld", (long)i]];
        [col.headerCell setTitle:title];
        [col setWidth:osui_table_column_width(nsTitles, target.rows, i)];
        [table addTableColumn:col];
      }
      [table reloadData];

      if (selected >= 0 && selected < (NSInteger)target.rows.count) {
        target.suppressEvent = YES;
        [table selectRowIndexes:[NSIndexSet indexSetWithIndex:selected]
             byExtendingSelection:NO];
        target.suppressEvent = NO;
      }
    }
  });

  [nsTitles release];   // balance the alloc above
}

// Returns the current headers as a java.lang.String[]. The values are read on
// the main thread (AppKit is not thread-safe) one at a time and converted here.
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nTableGetColumns(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block NSArray *columns = nil;
  osui_on_main(^{
    OsuiTableTarget *target = osui_table_target(handle);
    if (target) columns = target.columns;
  });

  jsize count = columns ? (jsize)[columns count] : 0;
  jclass stringClass = (*env)->FindClass(env, "java/lang/String");
  jobjectArray result = (*env)->NewObjectArray(env, count, stringClass, NULL);
  for (jsize i = 0; i < count; i++) {
    __block NSString *element = nil;
    if (columns) {
      osui_on_main(^{ element = [columns objectAtIndex:i]; });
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

// Replaces the whole grid. The Java String[][] is converted to an immutable
// NSArray<NSArray<NSString *> *> on this thread (the inner arrays are
// autoreleased values retained by the outer array, so only the outer array
// needs the manual balance), then handed to the table on the main thread.
// A replaced grid starts with nothing selected: reloadData keeps an in-range
// selection by itself, so the function deselects explicitly (silently) after
// the reload.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetRows(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray rows) {
  (void)thiz;
  osui_store_vm(env);
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;

  NSMutableArray *tmp = [NSMutableArray array];
  jsize rowCount = rows ? (*env)->GetArrayLength(env, rows) : 0;
  for (jsize r = 0; r < rowCount; r++) {
    jobjectArray cells = (jobjectArray)(*env)->GetObjectArrayElement(env, rows, r);
    NSMutableArray *rowTmp = [NSMutableArray array];
    jsize cellCount = cells ? (*env)->GetArrayLength(env, cells) : 0;
    for (jsize c = 0; c < cellCount; c++) {
      jstring element = (jstring)(*env)->GetObjectArrayElement(env, cells, c);
      [rowTmp addObject:osui_nsstring(env, element, "")];
      if (element) (*env)->DeleteLocalRef(env, element);
    }
    [tmp addObject:[NSArray arrayWithArray:rowTmp]];   // retained by the outer array
    if (cells) (*env)->DeleteLocalRef(env, cells);
  }
  NSArray *nsRows = [[NSArray alloc] initWithArray:tmp];   // retained; we own it

  osui_on_main(^{
    @autoreleasepool {
      OsuiTableTarget *target = osui_table_target(handle);
      if (!target) return;
      target.rows = nsRows;
      osui_table_refit_columns(table, target.columns, target.rows);
      [table reloadData];
      if (table.selectedRow >= 0) {
        target.suppressEvent = YES;
        [table deselectAll:nil];
        target.suppressEvent = NO;
      }
    }
  });

  [nsRows release];   // balance the alloc above
}

// Returns the current grid as a java.lang.String[][]: one row array per grid
// row, each converted element by element on the main thread (AppKit is not
// thread-safe) and turned into Java strings here. The outer array's component
// type is the row type String[] — storing String[] rows into a String[]
// would raise an ArrayStoreException.
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nTableGetRows(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block NSArray *rows = nil;
  osui_on_main(^{
    OsuiTableTarget *target = osui_table_target(handle);
    if (target) rows = target.rows;
  });

  jsize rowCount = rows ? (jsize)[rows count] : 0;
  jclass stringClass = (*env)->FindClass(env, "java/lang/String");
  jclass rowClass = (*env)->FindClass(env, "[Ljava/lang/String;");
  jobjectArray result = (*env)->NewObjectArray(env, rowCount, rowClass, NULL);
  for (jsize r = 0; r < rowCount; r++) {
    __block NSArray *cells = nil;
    osui_on_main(^{
      cells = [rows objectAtIndex:r];
    });
    jsize cellCount = cells ? (jsize)[cells count] : 0;
    jobjectArray rowArray = (*env)->NewObjectArray(env, cellCount, stringClass, NULL);
    for (jsize c = 0; c < cellCount; c++) {
      __block NSString *element = nil;
      if (cells) {
        osui_on_main(^{ element = [cells objectAtIndex:c]; });
      }
      const char *utf8 = element ? [element UTF8String] : "";
      jstring jstr = (*env)->NewStringUTF(env, utf8);
      if (rowArray) {
        (*env)->SetObjectArrayElement(env, rowArray, c, jstr);
      }
      if (jstr) (*env)->DeleteLocalRef(env, jstr);
    }
    if (result) {
      (*env)->SetObjectArrayElement(env, result, r, rowArray);
    }
    if (rowArray) (*env)->DeleteLocalRef(env, rowArray);
  }
  return result;
}

// Selects a row without firing an event: the delegate consults the
// `suppressEvent` flag, so a programmatic write stays silent. An out-of-range
// index is ignored, matching the list box and the combo box.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTableTarget *target = osui_table_target(handle);
      if (!target) return;
      if (index < 0 || index >= (NSInteger)target.rows.count) return;
      target.suppressEvent = YES;
      [table selectRowIndexes:[NSIndexSet indexSetWithIndex:index]
           byExtendingSelection:NO];
      target.suppressEvent = NO;
    }
  });
}

// The table's `selectedRow` is authoritative and already settled: AppKit
// writes it before it posts the selection-changed notification.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nTableGetSelectedIndex(JNIEnv *env,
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
// the panels and the other layout containers, which have none.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;
  osui_on_main(^{
    [table setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTableIsEnabled(JNIEnv *env,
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
// hiding it hides the bezel, the scrollers and the rows together.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTableTarget *target = osui_table_target(handle);
      if (target && target.scrollView) {
        [target.scrollView setHidden:!(BOOL)visible];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTableIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block BOOL hidden = YES;
  osui_on_main(^{
    OsuiTableTarget *target = osui_table_target(handle);
    hidden = (target && target.scrollView) ? [target.scrollView isHidden] : YES;
  });
  return (jboolean)!hidden;
}

// Geometry is applied to the scroll view. Unlike the list box, the columns
// keep their own widths: a table's columns are sized to their content, and a
// grid wider than the frame scrolls horizontally instead of being stretched.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTableTarget *target = osui_table_target(handle);
      if (target && target.scrollView) {
        [target.scrollView setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
      }
    }
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  osui_on_main(^{
    OsuiTableTarget *target = osui_table_target(handle);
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
// Table: Scala selection callback registration
// ---------------------------------------------------------------------------
// Shares the combo box's registration table and SelectionCallback contract: a
// table reports the same SelectionChangeEvent (the newly selected row), so it
// routes through the same dispatch as the combo box, the list box and the
// segmented control. At most one registration per native handle; a NULL
// callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetSelectionChangedCallback(JNIEnv *env,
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
// Test helper: select a row as if the user picked it from the grid.
//
// This drives AppKit's real selection path (`selectRowIndexes:`), which fires
// the delegate, which fires the Scala callback — so the registration and
// dispatch logic is genuinely exercised rather than bypassed. The delegate's
// `suppressEvent` flag is cleared so the event is reported, exactly as a user
// pick would be. Unlike the combo box the whole path is synchronous (the
// table's `selectedRow` is settled by the time the delegate runs), so the
// caller observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTableSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSTableView *table = (NSTableView *)(intptr_t)handle;
  if (!table) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTableTarget *target = osui_table_target(handle);
      if (target) {
        target.suppressEvent = NO;
      }
      if (target && index >= 0 && index < (NSInteger)target.rows.count) {
        [table selectRowIndexes:[NSIndexSet indexSetWithIndex:index]
             byExtendingSelection:NO];
      }
    }
  });
}