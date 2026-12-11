// Context menu (pop-up menu) — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.
//
// A context menu is the same shape as a menu-bar menu — an NSMenuItem
// carrying its own submenu — but it is installed in no bar: nContextMenuCreate
// builds the carrier and nothing more. The menu items a later step adds go
// through the menu item functions unchanged (they operate on the carrier's
// submenu), so this file is only the context-menu-specific surface: create,
// attach, isAttached and popUp.
//
// The right-click hook is `view.menu`: AppKit pops up a view's contextual menu
// when the user right-clicks (control-clicks) the view, so attaching is a
// single property write — no event handler, no hit-testing. A window's handle
// resolves to its content view; a handle that is neither an NSView nor an
// NSWindow (an alert, say) has no view to carry a menu, so attaching to it is
// a no-op. (Probe-verified selectors: NSView.menu, NSMenu
// popUpMenuPositioningItem:atLocation:inView:.)
//
// popUp positions the menu at a point: relative to the view the menu is
// attached to when it is attached — the registry below remembers which view
// that is — and in screen coordinates when it is not. Tracking is a nested
// modal session that runs until the menu is dismissed, so popUp blocks its
// caller; the block always runs on the main thread, which osui_on_main
// guarantees.
//
// The registry is only touched inside osui_on_main blocks, so every read and
// write happens on the main queue and needs no lock of its own.
//
// Lifetime: the carrier, its submenu and the registry are created with
// alloc/init and deliberately never released (this module is compiled without
// ARC), so they outlive the Scala wrappers that serve them.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Context menu helpers
// ---------------------------------------------------------------------------

// The view a widget handle resolves to for contextual-menu purposes: an
// NSView is its own view, a window contributes its content view, and anything
// else (an alert, a headless object) has no view and resolves to nil.
static NSView *osui_context_menu_view(id widget) {
  if ([widget isKindOfClass:[NSView class]]) return (NSView *)widget;
  if ([widget isKindOfClass:[NSWindow class]]) return [(NSWindow *)widget contentView];
  return nil;
}

// The cm -> view registry, created on first use. Only ever called from an
// osui_on_main block, so the lazy init is single-threaded.
static NSMutableDictionary *osui_context_menu_views(void) {
  if (!g_contextMenuViews) {
    g_contextMenuViews = [[NSMutableDictionary alloc] init];
  }
  return g_contextMenuViews;
}

// ---------------------------------------------------------------------------
// Context menu JNI functions
// ---------------------------------------------------------------------------

// Create a context menu: an NSMenuItem carrying an empty submenu, installed
// in no bar. The carrier's handle is the menu's handle; its submenu is what
// gets installed on a view when the menu is attached.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nContextMenuCreate(JNIEnv *env, jobject thiz) {
  (void)env;
  (void)thiz;
  osui_store_vm(env);
  __block NSMenuItem *carrier = nil;
  osui_on_main(^{
    @autoreleasepool {
      carrier = [[NSMenuItem alloc] init];
      [carrier setSubmenu:[[NSMenu alloc] init]];
    }
  });
  return (jlong)(intptr_t)carrier;
}

// Attach `menu` to the widget's view — the right-click hook. A `menu` of 0
// detaches. Whatever the view carried before is retired first: a detached or
// replaced menu must not keep a registry entry, or popUp would position it
// against a view it no longer belongs to.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nContextMenuAttach(JNIEnv *env, jobject thiz,
    jlong handle, jlong menu) {
  (void)env;
  (void)thiz;
  id widget = (id)(intptr_t)handle;
  if (!widget) return;
  NSMenuItem *carrier = (NSMenuItem *)(intptr_t)menu;
  osui_on_main(^{
    @autoreleasepool {
      NSView *view = osui_context_menu_view(widget);
      if (!view) return;
      NSMenu *old = [view menu];
      if (old) {
        // Retire the registry entry of the menu the view carried before.
        for (NSNumber *key in [osui_context_menu_views() allKeys]) {
          NSMenuItem *c = (NSMenuItem *)(intptr_t)key.longValue;
          if ([c submenu] == old) {
            [g_contextMenuViews removeObjectForKey:key];
            break;
          }
        }
      }
      if (carrier) {
        NSMenu *sub = [carrier submenu];
        if (!sub) {
          sub = [[NSMenu alloc] init];
          [carrier setSubmenu:sub];
        }
        [view setMenu:sub];
        [osui_context_menu_views() setObject:view forKey:@(menu)];
      } else {
        [view setMenu:nil];
      }
    }
  });
}

// Whether a context menu is currently attached to the widget's view — the
// native round-trip of the attach hook. For tests.
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nContextMenuIsAttached(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  id widget = (id)(intptr_t)handle;
  if (!widget) return JNI_FALSE;
  __block jboolean attached = JNI_FALSE;
  osui_on_main(^{
    NSView *view = osui_context_menu_view(widget);
    attached = (view && [view menu] != nil) ? JNI_TRUE : JNI_FALSE;
  });
  return attached;
}

// Pop the menu up at the point (`x`, `y`) and block until it is dismissed.
// The point is relative to the view the menu is attached to when it is
// attached — the registry remembers which view that is — and in screen
// coordinates when it is not (a nil inView). Tracking runs until the menu is
// dismissed, so this blocks its caller.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nContextMenuPopUp(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y) {
  (void)env;
  (void)thiz;
  NSMenuItem *carrier = (NSMenuItem *)(intptr_t)handle;
  if (!carrier) return;
  osui_on_main(^{
    NSMenu *sub = [carrier submenu];
    if (!sub) return;
    NSView *view = nil;
    if (g_contextMenuViews) {
      view = [g_contextMenuViews objectForKeyedSubscript:@(handle)];
    }
    [sub popUpMenuPositioningItem:nil atLocation:NSMakePoint(x, y) inView:view];
  });
}