// View reparent — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// View reparent
//
// Move a widget to another container or window after creation: detach it from
// its current superview, then re-attach it under the new parent (the same
// attach rules osui_attach_view applies — a window's content view or another
// view). Must be called on the main thread.
//
// Note this is the native reparent only: the Scala-side child bookkeeping of
// the old and new parents is the caller's concern (the container APIs that
// adopt existing widgets — stack, split pane — keep their own lists in step).
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nViewReparent(JNIEnv *env, jobject thiz,
    jlong view, jlong parent) {
  (void)env;
  (void)thiz;
  NSView *v = (NSView *)(intptr_t)view;
  id parentView = (id)(intptr_t)parent;
  if (!v || !parentView) return;
  osui_on_main(^{
    [v removeFromSuperview];
    osui_attach_view(parentView, v);
  });
}

// ---------------------------------------------------------------------------
// View autoresizing mask
//
// Set the mask that decides how a view follows its superview's resize (the
// NSViewAutoresizingMask bits: a bit set makes that margin or dimension
// flexible, a bit unset keeps it fixed — probe-verified). The mask is applied
// to the view the parent actually holds: a widget whose handle is an inner
// view (a text area's text view, a table's outline view) sits inside a clip
// view inside a scroll view, and it is the scroll view that is attached to the
// parent — so the walk climbs past the clip and scroll views to the outermost
// view of the chain. A widget attached directly (a panel, a stack, a mouse)
// has no clip/scroll parent and gets the mask on its own view.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nViewSetAutoresizingMask(JNIEnv *env, jobject thiz,
    jlong handle, jint mask) {
  (void)env;
  (void)thiz;
  NSView *v = (NSView *)(intptr_t)handle;
  if (!v) return;
  osui_on_main(^{
    NSView *target = v;
    while (target.superview &&
           ([target.superview isKindOfClass:[NSClipView class]] ||
            [target.superview isKindOfClass:[NSScrollView class]])) {
      target = target.superview;
    }
    target.autoresizingMask = (NSAutoresizingMaskOptions)mask;
  });
}