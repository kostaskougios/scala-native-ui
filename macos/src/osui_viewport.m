// Viewport — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.
//
// A viewport is a window-attached scroll surface: an NSScrollView attached to
// the window's content view and pinned to fill it (by its autoresizing mask),
// so it carries no geometry the caller has to manage. It is distinct from the
// scroller (a parented scrollable content container): the viewport belongs to
// the window and fills it, rather than being parented into a view with bounds
// of its own.
//
// The viewport holds at most one piece of content: the content is adopted as
// the scroll view's document view (the same mechanism the scroller uses). The
// content keeps its own size, which is the size of the scrollable area. The
// viewport fires no events of its own — scrolling is a view action, not a user
// gesture the viewport reports.
//
// The handle is the NSScrollView. It is created with alloc/init (this module
// is compiled without ARC) and is a plain NSScrollView — no subclass, no
// target and no registry entry — so the disposal module's generic view branch
// releases it.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Viewport JNI functions
// ---------------------------------------------------------------------------

// Create a viewport and attach it to the window, filling its content view. The
// autoresizing mask keeps the viewport filling the window as it resizes.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nViewportCreate(JNIEnv *env, jobject thiz,
    jlong window) {
  (void)thiz;
  osui_store_vm(env);
  id parent = (id)(intptr_t)window;
  __block NSScrollView *scroll = nil;
  osui_on_main(^{
    @autoreleasepool {
      // Fill the content view's current size; the autoresizing mask keeps the
      // viewport filling the window as it resizes.
      CGFloat w = 320;
      CGFloat h = 240;
      if ([parent isKindOfClass:[NSWindow class]]) {
        NSView *content = [(NSWindow *)parent contentView];
        if (content) {
          w = [content bounds].size.width;
          h = [content bounds].size.height;
        }
      }
      NSRect frame = NSMakeRect(0, 0, w, h);
      scroll = [[NSScrollView alloc] initWithFrame:frame];
      // Fill the content view: both dimensions flexible, so the viewport
      // tracks the window's size.
      [scroll setAutoresizingMask:NSViewWidthSizable | NSViewHeightSizable];
      [scroll setHasVerticalScroller:YES];
      [scroll setHasHorizontalScroller:YES];
      osui_attach_view(parent, scroll);
    }
  });
  return (jlong)(intptr_t)scroll;
}

// Adopt `child` as the viewport's content: detach it from any previous parent
// and make it the scroll view's document view. The content keeps its own
// frame, which is the size of the scrollable area.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nViewportSetContent(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  NSScrollView *scroll = (NSScrollView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!scroll || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      [view removeFromSuperview];
      [scroll setDocumentView:view];
    }
  });
}

// Detach the viewport's content, if it is `child`. The content view is left
// alive (this module never releases views); the viewport simply shows none.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nViewportRemoveContent(JNIEnv *env, jobject thiz,
    jlong handle, jlong child) {
  (void)env;
  (void)thiz;
  NSScrollView *scroll = (NSScrollView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)child;
  if (!scroll || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      if ([scroll documentView] != view) return;   // not the content
      [view removeFromSuperview];
      [scroll setDocumentView:nil];
    }
  });
}

// Visibility applies to the scroll view: it is the widget on screen, so hiding
// it hides the whole viewport (and the content with it).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nViewportSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSScrollView *scroll = (NSScrollView *)(intptr_t)handle;
  if (!scroll) return;
  osui_on_main(^{
    [scroll setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nViewportIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSScrollView *scroll = (NSScrollView *)(intptr_t)handle;
  if (!scroll) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [scroll isHidden]; });
  return (jboolean)!hidden;
}