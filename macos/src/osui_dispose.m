// Resource / native-handle disposal — part of the os-ui macOS native module.
//
// This module releases the native resources a component holds, and makes the
// handle inert: the Scala side nulls the handle after this returns, so every
// later call on the disposed component is a no-op (the native guards on a
// nil handle). It is the one place in the module that actually releases —
// every other file deliberately never releases (this module is compiled
// without ARC).
//
// Two phases, in order:
//
//   1. Unregister every callback registration for the handle (action, close,
//      window drop, text, toggle, selection, value, date, color, font, file,
//      dialog, alert, rating, tick, key, focus and mouse). JNI global
//      references are deleted, so a fire can no longer reach a Scala listener
//      that the caller dropped, and no global ref leaks.
//   2. On the main queue, release the native object — the view, the window,
//      the alert, the menu, the radio group or the timer target — and its
//      owned resources (the scroll view a target retains, the dispatch source
//      a timer owns, the context-menu registry entry that retains a view).
//
// Views are released by the class AppKit gives them: NSView subclasses are
// released after being removed from their superview, a window is untracked
// and released, a timer is cancelled and released, and an alert or menu is
// released outright. Menu items inside a submenu are owned by that submenu,
// so they are not released here — the submenu (and its items) is released
// when the enclosing menu is disposed.
// ---------------------------------------------------------------------------

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Callback unregistration
//
// Every registration table holds the same 24-byte struct (handle @0, cls @8,
// callback @16) except the close and window-drop tables, which hold 16-byte
// structs (handle @0, callback @8). The macros below walk the table, delete
// the handle's global refs and compact the table, mirroring the removal logic
// in the registration functions.
// ---------------------------------------------------------------------------
#define OSUI_UNREGISTER_CLS(table, count)                                          \
  do {                                                                             \
    pthread_mutex_lock(&g_lock);                                                   \
    int slot = -1;                                                                 \
    for (int i = 0; i < (count); i++) {                                            \
      if ((table)[i].handle == handle) { slot = i; break; }                        \
    }                                                                              \
    if (slot >= 0) {                                                               \
      if ((table)[slot].callback) (*env)->DeleteGlobalRef(env, (table)[slot].callback); \
      if ((table)[slot].cls) (*env)->DeleteGlobalRef(env, (table)[slot].cls);      \
      if (slot != (count) - 1) (table)[slot] = (table)[(count) - 1];               \
      memset(&(table)[(count) - 1], 0, sizeof((table)[0]));                         \
      (count)--;                                                                   \
    }                                                                              \
    pthread_mutex_unlock(&g_lock);                                                 \
  } while (0)

#define OSUI_UNREGISTER_CLOSE(table, count)                                        \
  do {                                                                             \
    pthread_mutex_lock(&g_lock);                                                   \
    int slot = -1;                                                                 \
    for (int i = 0; i < (count); i++) {                                            \
      if ((table)[i].handle == handle) { slot = i; break; }                        \
    }                                                                              \
    if (slot >= 0) {                                                               \
      if ((table)[slot].callback) (*env)->DeleteGlobalRef(env, (table)[slot].callback); \
      if (slot != (count) - 1) (table)[slot] = (table)[(count) - 1];               \
      memset(&(table)[(count) - 1], 0, sizeof((table)[0]));                         \
      (count)--;                                                                   \
    }                                                                              \
    pthread_mutex_unlock(&g_lock);                                                 \
  } while (0)

static void osui_unregister_all_callbacks(JNIEnv *env, jlong handle) {
  OSUI_UNREGISTER_CLS(g_cbs, g_cbCount);
  OSUI_UNREGISTER_CLOSE(g_closes, g_closeCount);
  OSUI_UNREGISTER_CLOSE(g_windowDrops, g_windowDropCount);
  OSUI_UNREGISTER_CLS(g_texts, g_textCount);
  OSUI_UNREGISTER_CLS(g_toggles, g_toggleCount);
  OSUI_UNREGISTER_CLS(g_selections, g_selectionCount);
  OSUI_UNREGISTER_CLS(g_values, g_valueCount);
  OSUI_UNREGISTER_CLS(g_dates, g_dateCount);
  OSUI_UNREGISTER_CLS(g_colors, g_colorCount);
  OSUI_UNREGISTER_CLS(g_fonts, g_fontCount);
  OSUI_UNREGISTER_CLS(g_files, g_fileCount);
  OSUI_UNREGISTER_CLS(g_dialogs, g_dialogCount);
  OSUI_UNREGISTER_CLS(g_alerts, g_alertCount);
  OSUI_UNREGISTER_CLS(g_ratings, g_ratingCount);
  OSUI_UNREGISTER_CLS(g_ticks, g_tickCount);
  OSUI_UNREGISTER_CLS(g_keys, g_keyCount);
  OSUI_UNREGISTER_CLS(g_focuses, g_focusCount);
  OSUI_UNREGISTER_CLS(g_mouses, g_mouseCount);
}

// ---------------------------------------------------------------------------
// Per-widget target removal
//
// The dictionary-backed targets (scroll views, remembered intents, …) are
// retained by their dictionary. Removing the entry and releasing the target
// releases what it owns — e.g. the scroll view of a list box, table, tree,
// browser or text area.
// ---------------------------------------------------------------------------
static id osui_release_target(NSMutableDictionary *dict, jlong handle) {
  if (!dict) return nil;
  NSNumber *key = [NSNumber numberWithLongLong:handle];
  id target = [dict objectForKeyedSubscript:key];
  if (!target) return nil;
  [dict removeObjectForKey:key];
  return target;
}

// ---------------------------------------------------------------------------
// The disposal entry point
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDispose(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  if (handle == 0) return;
  osui_store_vm(env);

  osui_unregister_all_callbacks(env, handle);

  osui_on_main(^{
    @autoreleasepool {
      id obj = (id)(intptr_t)handle;

      // Timer: cancel the dispatch source and release the target.
      if ([obj isKindOfClass:[OsuiTimerTarget class]]) {
        OsuiTimerTarget *t = (OsuiTimerTarget *)obj;
        if (t.source) {
          dispatch_source_cancel(t.source);
          dispatch_release(t.source);
          t.source = nil;
        }
        [t release];
        return;
      }

      // Main window: close it if it is showing, release the delegate — the
      // window does not retain it and it would otherwise leak — untrack it,
      // then release it. Both window classes are created with
      // `setReleasedWhenClosed:NO`, so the close does not release the window;
      // the release below is the one that ends it. The window releases its
      // content view and everything still in it.
      if ([obj isKindOfClass:[OsuiWindow class]]) {
        NSWindow *win = (NSWindow *)obj;
        if ([win isVisible]) [win close];
        id delegate = [win delegate];
        if (delegate) [delegate release];
        [g_windows removeObjectIdenticalTo:obj];
        [win release];
        return;
      }

      // Dialog window (plain NSWindow, not tracked): close it if it is
      // showing, release the target and the window.
      if ([obj isKindOfClass:[NSWindow class]]) {
        NSWindow *win = (NSWindow *)obj;
        if ([win isVisible]) [win close];
        id target = osui_release_target(g_dialogTargets, handle);
        if (target) [target release];
        [win release];
        return;
      }

      // Radio group (not a view): release every member's target first — each
      // target retains the group, so the group's retain count only reaches
      // zero once every member target is gone — then release the group, whose
      // dealloc releases the parent view it retained and the members array.
      if ([obj isKindOfClass:[OsuiRadioGroup class]]) {
        OsuiRadioGroup *group = (OsuiRadioGroup *)obj;
        for (NSButton *button in group.members) {
          OsuiRadioTarget *target = (OsuiRadioTarget *)[button target];
          if ([target isKindOfClass:[OsuiRadioTarget class]]) {
            [target release];
          }
        }
        [group release];
        return;
      }

      // Alert: release it.
      if ([obj isKindOfClass:[NSAlert class]]) {
        [(NSAlert *)obj release];
        return;
      }

      // Menu bar (the only NSMenu the bridge creates — every other NSMenu is
      // an internal submenu): detach it from the app, then release it, which
      // releases its menus, their submenus and their items.
      if ([obj isKindOfClass:[NSMenu class]]) {
        if ([NSApp mainMenu] == obj) {
          [NSApp setMainMenu:nil];
        }
        [(NSMenu *)obj release];
        return;
      }

      // Menu items: a context-menu carrier or a top-level menu carries a
      // submenu and is released; a plain item inside a submenu is owned by
      // that submenu and is not released here.
      if ([obj isKindOfClass:[NSMenuItem class]]) {
        NSMenuItem *item = (NSMenuItem *)obj;
        // Context menu: detach from the view and drop the registry entry (the
        // registry retains the view).
        if (g_contextMenuViews) {
          NSView *view = [g_contextMenuViews objectForKeyedSubscript:@(handle)];
          if (view) {
            [view setMenu:nil];
            [g_contextMenuViews removeObjectForKey:@(handle)];
          }
        }
        // Top-level menu: remove it from the bar.
        NSMenu *bar = [NSApp mainMenu];
        if (bar) {
          for (NSMenuItem *i in [bar itemArray]) {
            if (i == item) { [bar removeItem:item]; break; }
          }
        }
        if ([item submenu]) {
          [item release];
        }
        return;
      }

      // Toolbar: it is not a view, so the view branch below would not match it.
      // Detach it from the window that holds it (the window's `toolbar` property
      // is strong, and it is the only retain keeping the toolbar alive once the
      // creation retain is dropped), release each item the toolbar holds, then
      // release the toolbar and its delegate target. The delegate target owns the
      // item list; releasing it releases the list, which releases the items it
      // still holds.
      if ([obj isKindOfClass:[NSToolbar class]]) {
        NSToolbar *tb = (NSToolbar *)obj;
        for (NSWindow *win in g_windows) {
          if ([win toolbar] == tb) { [win setToolbar:nil]; break; }
        }
        for (NSToolbarItem *item in [tb items]) {
          [item release];
        }
        [tb release];
        id target = osui_release_target(g_toolbarTargets, handle);
        if (target) [target release];
        return;
      }

      // Views.
      if ([obj isKindOfClass:[NSView class]]) {
        NSView *view = (NSView *)obj;

        // Scroll-view-backed widgets (list box, table, tree, browser, text
        // area): the handle is the inner view — the table, outline, browser or
        // text view itself — not the scroll view the parent actually holds.
        // The target retains the scroll view, which retains the inner view, so
        // the release order is: detach the scroll view from its parent,
        // release the target (dropping its retain on the scroll view), release
        // the scroll view (dropping its retain on the inner view), then
        // release the inner view itself.
        id target = osui_release_target(g_listTargets, handle);
        if (!target) target = osui_release_target(g_tableTargets, handle);
        if (!target) target = osui_release_target(g_treeTargets, handle);
        if (!target) target = osui_release_target(g_browserTargets, handle);
        if (!target) target = osui_release_target(g_areaTargets, handle);
        if (target) {
          NSScrollView *scroll = nil;
          if ([target respondsToSelector:@selector(scrollView)]) {
            scroll = [target scrollView];
          }
          if (scroll) [scroll removeFromSuperview];
          [target release];
          if (scroll) [scroll release];
          [view release];
          return;
        }

        // Drop any context-menu registry entry pointing at this view — the
        // registry retains the view, and the entry must go before the release.
        if (g_contextMenuViews) {
          NSMutableArray *stale = nil;
          for (NSNumber *key in [g_contextMenuViews allKeys]) {
            if ([g_contextMenuViews objectForKeyedSubscript:key] == view) {
              if (!stale) stale = [NSMutableArray array];
              [stale addObject:key];
            }
          }
          for (NSNumber *key in stale) {
            [g_contextMenuViews removeObjectForKey:key];
          }
        }

        // Release the dictionary-backed targets, then the view itself.
        target = osui_release_target(g_textTargets, handle);     if (target) [target release];
        target = osui_release_target(g_sliderTargets, handle);   if (target) [target release];
        target = osui_release_target(g_progressTargets, handle); if (target) [target release];
        target = osui_release_target(g_spinTargets, handle);     if (target) [target release];
        target = osui_release_target(g_dateTargets, handle);     if (target) [target release];
        target = osui_release_target(g_colorTargets, handle);    if (target) [target release];
        target = osui_release_target(g_fontTargets, handle);     if (target) [target release];
        target = osui_release_target(g_fileTargets, handle);     if (target) [target release];
        target = osui_release_target(g_ratingTargets, handle);   if (target) [target release];
        target = osui_release_target(g_boxTargets, handle);      if (target) [target release];
        target = osui_release_target(g_stackTargets, handle);    if (target) [target release];
        target = osui_release_target(g_tabTargets, handle);      if (target) [target release];
        target = osui_release_target(g_splitTargets, handle);    if (target) [target release];
        target = osui_release_target(g_calendarTargets, handle);  if (target) [target release];

        [view removeFromSuperview];
        [view release];
        return;
      }
    }
  });
}
