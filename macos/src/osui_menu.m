// Menu bar (application menu) — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Menu bar (application menu)
//
// On macOS the menu bar is application-global: NSApp.mainMenu is a single
// NSMenu that every window shares, so the per-window menu of other toolkits
// is this one bar. nMenuBarCreate builds an NSMenu and installs it as the
// application's main menu; each top-level menu is an NSMenuItem in that menu
// carrying its own — initially empty — submenu NSMenu, which the menu items
// of a later step will be added to.
//
// NSApp is a null-unspecified extern that stays NULL until
// [NSApplication sharedApplication] has run, so nMenuBarCreate makes sure the
// application object exists before installing the bar: without it,
// setMainMenu: would be a message to nil and the bar would never appear.
//
// The bar's menu count and each menu's title are read back across the main
// queue like every other property here. A menu's title is a read-write copy
// property, so its getter hands back the item's own ivar — alive for as long
// as the (never-released) item — and the read-write pattern is safe; the
// count is a plain method result.
//
// Lifetime: the bar, its items and their submenus are created with alloc/init
// and deliberately never released (this module is compiled without ARC), so
// they outlive the Scala wrappers that serve them.
// ---------------------------------------------------------------------------

JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuBarCreate(JNIEnv *env, jobject thiz) {
  (void)thiz;
  osui_store_vm(env);
  __block NSMenu *bar = nil;
  osui_on_main(^{
    @autoreleasepool {
      // Make sure the application object exists so the bar is really
      // installed; sharedApplication is idempotent.
      [NSApplication sharedApplication];
      bar = [[NSMenu alloc] init];
      [NSApp setMainMenu:bar];
    }
  });
  return (jlong)(intptr_t)bar;
}

// Append a top-level menu named `title` to the bar and return its handle: the
// new NSMenuItem, which carries an initially empty submenu. A top-level menu
// is a menu item with no action of its own — its title names it in the bar —
// and every one carries a submenu, ready for the menu items a later step will
// add.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuBarAddMenu(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  (void)thiz;
  NSMenu *bar = (NSMenu *)(intptr_t)handle;
  if (!bar) return 0;
  NSString *nsTitle = osui_nsstring(env, title, "");
  __block NSMenuItem *item = nil;
  osui_on_main(^{
    @autoreleasepool {
      // An init'd item already has a NULL action and an empty key equivalent.
      item = [[NSMenuItem alloc] init];
      [item setTitle:nsTitle];
      [item setSubmenu:[[NSMenu alloc] init]];
      [bar addItem:item];
    }
  });
  return (jlong)(intptr_t)item;
}

// Remove a top-level menu from the bar. The Scala side only removes menus it
// owns, so this always removes a menu the bar holds.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuBarRemoveMenu(JNIEnv *env, jobject thiz,
    jlong handle, jlong menu) {
  (void)env;
  (void)thiz;
  NSMenu *bar = (NSMenu *)(intptr_t)handle;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)menu;
  if (!bar || !item) return;
  osui_on_main(^{
    [bar removeItem:item];
  });
}

// Append a submenu named `title` to the menu and return its handle: the new
// NSMenuItem, which carries an initially empty submenu. The carrier has no
// action target of its own — its submenu is the whole point — and the menu
// and menu item functions serve it unchanged: they resolve `[parent submenu]`
// and append to it, so a submenu nests to any depth with the same API.
//
// Lifetime: like the bar's own items, the carrier and its submenu are created
// with alloc/init and deliberately never released (this module is compiled
// without ARC); a submenu lives for the lifetime of the menu bar.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuAddSubmenu(JNIEnv *env, jobject thiz,
    jlong menu, jstring title) {
  (void)thiz;
  osui_store_vm(env);
  NSMenuItem *parent = (NSMenuItem *)(intptr_t)menu;
  if (!parent) return 0;
  NSString *nsTitle = osui_nsstring(env, title, "");
  __block NSMenuItem *item = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSMenu *sub = [parent submenu];
      if (!sub) {
        sub = [[NSMenu alloc] init];
        [parent setSubmenu:sub];
      }
      item = [[NSMenuItem alloc] init];
      [item setTitle:nsTitle];
      [item setSubmenu:[[NSMenu alloc] init]];
      [sub addItem:item];
    }
  });
  return (jlong)(intptr_t)item;
}

// The number of top-level menus the bar currently holds.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nMenuBarGetMenuCount(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSMenu *bar = (NSMenu *)(intptr_t)handle;
  if (!bar) return 0;
  __block jint count = 0;
  osui_on_main(^{
    count = (jint)[bar numberOfItems];
  });
  return count;
}

// A top-level menu's title. The title is a read-write copy property, so its
// getter hands back the item's own ivar — alive for as long as the
// (never-released) item — and the read-write pattern is safe.
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nMenuGetTitle(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  __block NSString *t = @"";
  if (item) {
    osui_on_main(^{ t = [item title]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  (void)thiz;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  if (!item) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    [item setTitle:nsTitle];
  });
}
// Set the title of a top-level menu's submenu — the application menu's
// dropdown. On macOS the bar renders the first top-level menu (the
// application menu) from its submenu's title, falling back to the process
// name when it is empty, so this is what makes the application menu read as
// the app's name rather than the process name. The item's own title (the
// Scala layer's read-back) is left untouched.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuSetSubmenuTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title) {
  (void)thiz;
  NSMenuItem *item = (NSMenuItem *)(intptr_t)handle;
  if (!item) return;
  NSString *nsTitle = osui_nsstring(env, title, "");
  osui_on_main(^{
    NSMenu *sub = [item submenu];
    if (sub) [sub setTitle:nsTitle];
  });
}
