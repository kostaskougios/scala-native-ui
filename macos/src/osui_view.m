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