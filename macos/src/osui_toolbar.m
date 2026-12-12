// Toolbar — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.
//
// Unlike every other widget here, a toolbar is not view-parented: it is
// window-attached (window.toolbar) and delegate-driven. NSToolbar.items is
// read-only — the items come from the delegate, which owns the item list and
// serves each item on demand. The handle is the NSToolbar; an item's handle is
// its NSToolbarItem.
//
// A bordered NSToolbarItem with a target/action is a clickable button. Its
// action routes through the generic osui_fire_click dispatcher (the same one a
// button and a menu item use), so no new callback machinery is introduced.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Toolbar delegate target
//
// NSToolbar is delegate-driven: its `delegate` property is weak, and the
// toolbar reads its items through the delegate's
// toolbarDefaultItemIdentifiers: / toolbarAllowedItemIdentifiers: /
// toolbar:itemForItemIdentifier:willBeInsertedIntoToolbar: hooks. This target
// owns the item list and serves each item on demand.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the toolbar it
// serves; the disposal module releases it when the toolbar goes. The item list
// it owns is retained here and released in dealloc.
// ---------------------------------------------------------------------------
@interface OsuiToolbarTarget : NSObject <NSToolbarDelegate>
{
  NSMutableArray<NSToolbarItem *> *items;
}

- (void)addItem:(NSToolbarItem *)item;
- (void)removeItem:(NSToolbarItem *)item;
- (NSArray<NSToolbarItem *> *)ownedItems;
@end

@implementation OsuiToolbarTarget

- (instancetype)init {
  if (self = [super init]) {
    // Retained (not autoreleased): the target owns the list for its lifetime.
    items = [[NSMutableArray alloc] init];
  }
  return self;
}

- (void)addItem:(NSToolbarItem *)item { [items addObject:item]; }

- (void)removeItem:(NSToolbarItem *)item { [items removeObjectIdenticalTo:item]; }

- (NSArray<NSToolbarItem *> *)ownedItems { return items; }

- (NSArray<NSToolbarItemIdentifier> *)toolbarDefaultItemIdentifiers:(NSToolbar *)toolbar {
  (void)toolbar;
  NSMutableArray *ids = [NSMutableArray array];
  for (NSToolbarItem *it in items) [ids addObject:[it itemIdentifier]];
  return ids;
}

- (NSArray<NSToolbarItemIdentifier> *)toolbarAllowedItemIdentifiers:(NSToolbar *)toolbar {
  return [self toolbarDefaultItemIdentifiers:toolbar];
}

- (NSToolbarItem *)toolbar:(NSToolbar *)toolbar
      itemForItemIdentifier:(NSToolbarItemIdentifier)itemIdentifier
  willBeInsertedIntoToolbar:(BOOL)flag {
  (void)flag;
  for (NSToolbarItem *it in items) {
    if ([[it itemIdentifier] isEqualToString:itemIdentifier]) return it;
  }
  return nil;
}

- (void)dealloc {
  [items release];
  [super dealloc];
}
@end

// ---------------------------------------------------------------------------
// Toolbar item action target
//
// A bordered NSToolbarItem with a target/action is a clickable button; its
// action fires the generic click dispatcher for the item's handle, exactly like
// a button and a menu item. NSToolbarItem's `target` property is weak, so this
// target is created with alloc/init and, like the button and menu-item targets,
// is deliberately never released here.
// ---------------------------------------------------------------------------
@interface OsuiToolbarItemTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;
- (void)fire:(id)sender;
@end

@implementation OsuiToolbarItemTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) { self->handle = h; }
  return self;
}

// AppKit calls this when the user activates the item.
- (void)fire:(id)sender {
  (void)sender;
  osui_fire_click(self->handle);
}
@end

// ---------------------------------------------------------------------------
// Toolbar (NSToolbar)
//
// Unique identifiers for the toolbars and their items: NSToolbar is created
// with an identifier and each item with one of its own, so both counters keep
// climbing for the life of the process.
// ---------------------------------------------------------------------------
static NSInteger g_toolbarIdCounter = 0;
static NSInteger g_toolbarItemIdCounter = 0;

// Create a toolbar and attach it to the window. The window's `toolbar` property
// is strong, so the window retains the toolbar from here on; the disposal module
// detaches it before releasing.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nToolbarCreate(JNIEnv *env, jobject thiz,
    jlong window) {
  (void)thiz;
  osui_store_vm(env);
  id win = (id)(intptr_t)window;
  __block NSToolbar *tb = nil;
  osui_on_main(^{
    @autoreleasepool {
      if (!win) return;
      NSString *ident = [NSString stringWithFormat:@"osui.toolbar.%ld",
          (long)(++g_toolbarIdCounter)];
      tb = [[NSToolbar alloc] initWithIdentifier:ident];
      OsuiToolbarTarget *target = [[OsuiToolbarTarget alloc] init];
      [tb setDelegate:target];
      if (!g_toolbarTargets) g_toolbarTargets = [[NSMutableDictionary alloc] init];
      g_toolbarTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)tb]] = target;
      [win setToolbar:tb];
    }
  });
  return (jlong)(intptr_t)tb;
}

// Append an item named `title` to the toolbar and return its handle. The item
// is added to the delegate's list first, then inserted into the toolbar: the
// insertion asks the delegate for the item by identifier, so the item must be
// in the list before the insert runs.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nToolbarAddItem(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  (void)thiz;
  osui_store_vm(env);
  NSToolbar *tb = (NSToolbar *)(intptr_t)handle;
  if (!tb) return 0;
  NSString *nsTitle = osui_nsstring(env, title, "");
  __block NSToolbarItem *item = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSString *ident = [NSString stringWithFormat:@"osui.item.%ld",
          (long)(++g_toolbarItemIdCounter)];
      item = [[NSToolbarItem alloc] initWithItemIdentifier:ident];
      [item setLabel:nsTitle];
      [item setPaletteLabel:nsTitle];
      [item setBordered:YES];
      OsuiToolbarItemTarget *target =
          [[OsuiToolbarItemTarget alloc] initWithHandle:(jlong)(intptr_t)item];
      [item setTarget:target];
      [item setAction:@selector(fire:)];
      OsuiToolbarTarget *delegate = (OsuiToolbarTarget *)[tb delegate];
      if ([delegate isKindOfClass:[OsuiToolbarTarget class]]) {
        [delegate addItem:item];
      }
      [tb insertItemWithItemIdentifier:ident atIndex:[tb.items count]];
    }
  });
  return (jlong)(intptr_t)item;
}

// Remove an item from the toolbar and from the delegate's list. An item the
// toolbar does not hold is left alone (the index lookup simply finds nothing).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nToolbarRemoveItem(JNIEnv *env, jobject thiz,
    jlong handle, jlong item) {
  (void)env;
  (void)thiz;
  NSToolbar *tb = (NSToolbar *)(intptr_t)handle;
  NSToolbarItem *child = (NSToolbarItem *)(intptr_t)item;
  if (!tb || !child) return;
  osui_on_main(^{
    @autoreleasepool {
      NSUInteger idx = [[tb items] indexOfObjectIdenticalTo:child];
      if (idx != NSNotFound) {
        [tb removeItemAtIndex:idx];
      }
      OsuiToolbarTarget *delegate = (OsuiToolbarTarget *)[tb delegate];
      if ([delegate isKindOfClass:[OsuiToolbarTarget class]]) {
        [delegate removeItem:child];
      }
    }
  });
}

// The number of items the toolbar currently holds.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nToolbarGetItemCount(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  NSToolbar *tb = (NSToolbar *)(intptr_t)handle;
  if (!tb) return 0;
  __block jint count = 0;
  osui_on_main(^{
    count = (jint)[tb.items count];
  });
  return count;
}

// The toolbar's own visibility — the one read-write visibility switch a toolbar
// has (an item's `visible` is read-only, so it is not exposed).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nToolbarSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSToolbar *tb = (NSToolbar *)(intptr_t)handle;
  if (!tb) return;
  osui_on_main(^{
    [tb setVisible:(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nToolbarIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL visible = NO;
  NSToolbar *tb = (NSToolbar *)(intptr_t)handle;
  if (tb) {
    osui_on_main(^{ visible = [tb isVisible]; });
  }
  return (jboolean)visible;
}

// An item's title — the label the toolbar shows for it. Same read-write copy
// pattern as the menu item's title.
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nToolbarItemGetTitle(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSToolbarItem *item = (NSToolbarItem *)(intptr_t)handle;
  __block NSString *t = @"";
  if (item) {
    osui_on_main(^{ t = [item label]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nToolbarItemSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  (void)thiz;
  NSToolbarItem *item = (NSToolbarItem *)(intptr_t)handle;
  if (!item) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [item setLabel:nsTitle];
    [item setPaletteLabel:nsTitle];
  });
}