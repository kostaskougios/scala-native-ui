// Status bar — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.
//
// AppKit has no dedicated per-window status bar, so the bridge builds one from
// a composite widget (the same trick the rating control uses): a container view
// pinned to the bottom of the window's content view, holding a label that
// carries the message. The container is the widget on screen — the handle is
// the container — and it is pinned to the bottom and stretched to the window's
// width by its autoresizing mask, so it carries no geometry the caller has to
// manage.
//
// The status bar carries no state of its own and fires no events: the message
// lives in the label's string value, read and written straight off it. The
// label is the container's only subview, so it is found by looking that subview
// up — no separate target and no registry entry are needed, and the disposal
// module's generic view branch releases the container (and with it the label).
//
// Lifetime: the container and the label are created with alloc/init (this
// module is compiled without ARC). The container is released by the disposal
// module when the status bar goes; the label, held only by its superview, goes
// with it.

#include "osui_internal.h"
#include "osui_jni.h"

// The strip's height; a status bar is a thin band, not a resizable pane.
static const CGFloat kOsuiStatusBarHeight = 28;

// The message label of the status bar with the given container, or NULL. The
// label is the container's only subview; the scan keeps this honest if the
// container is ever handed something else. Must be called on the main thread.
static NSTextField *osui_statusbar_label(NSView *bar) {
  if (!bar) return NULL;
  for (NSView *sv in [bar subviews]) {
    if ([sv isKindOfClass:[NSTextField class]]) return (NSTextField *)sv;
  }
  return NULL;
}

// ---------------------------------------------------------------------------
// Status bar JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nStatusBarCreate(JNIEnv *env, jobject thiz,
    jlong window) {
  (void)thiz;
  osui_store_vm(env);
  id parent = (id)(intptr_t)window;
  __block NSView *bar = nil;
  osui_on_main(^{
    @autoreleasepool {
      // Span the content view's current width; the autoresizing mask keeps the
      // strip stretched (and pinned to the bottom) as the window resizes.
      CGFloat width = 320;
      if ([parent isKindOfClass:[NSWindow class]]) {
        NSView *content = [(NSWindow *)parent contentView];
        if (content) {
          CGFloat w = [content bounds].size.width;
          if (w > 0) width = w;
        }
      }
      NSRect frame = NSMakeRect(0, 0, width, kOsuiStatusBarHeight);
      bar = [[NSView alloc] initWithFrame:frame];
      // Pin to the bottom of the content view and stretch to its width. The
      // content view is not flipped (AppKit's origin is the bottom-left), so
      // the flexible top margin (NSViewMaxYMargin) is what keeps the bottom
      // edge in place while the width tracks the window.
      [bar setAutoresizingMask:NSViewWidthSizable | NSViewMaxYMargin];

      // The message: a borderless, non-editable text field in label mode (the
      // same static-text appearance a Label uses), inset from the strip's
      // leading edge and vertically centred, its width tracking the strip.
      NSTextField *label = [[NSTextField alloc]
          initWithFrame:NSMakeRect(8, 6, width - 16, kOsuiStatusBarHeight - 12)];
      [label setStringValue:@""];
      [label setEditable:NO];
      [label setSelectable:NO];
      [label setBordered:NO];
      [label setBezeled:NO];
      [label setDrawsBackground:NO];
      // An `NSTextField` built in code without a colour keeps the toolkit's
      // fixed default — a dark glyph that vanishes on a dark-mode surface.
      // `labelColor` adapts: dark in light mode, light in dark mode.
      [label setTextColor:[NSColor labelColor]];
      [label setAutoresizingMask:NSViewWidthSizable];
      [bar addSubview:label];

      osui_attach_view(parent, bar);
    }
  });
  return (jlong)(intptr_t)bar;
}

// The message the bar shows, read straight off the label's string value.
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nStatusBarGetMessage(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSView *bar = (NSView *)(intptr_t)handle;
  __block NSString *t = @"";
  if (bar) {
    osui_on_main(^{
      NSTextField *label = osui_statusbar_label(bar);
      if (label) t = [label stringValue];
    });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

// Replaces the message; a programmatic write, like every other one here, is
// silent (the status bar fires no events).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStatusBarSetMessage(JNIEnv *env, jobject thiz,
    jlong handle, jstring message) {
  (void)thiz;
  NSView *bar = (NSView *)(intptr_t)handle;
  if (!bar) return;
  NSString *nsMsg = osui_nsstring(env, message, "");
  osui_on_main(^{
    NSTextField *label = osui_statusbar_label(bar);
    if (label) [label setStringValue:nsMsg];
  });
}

// Visibility applies to the container: it is the widget on screen, so hiding
// it hides the whole strip (and the message with it).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStatusBarSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSView *bar = (NSView *)(intptr_t)handle;
  if (!bar) return;
  osui_on_main(^{
    [bar setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nStatusBarIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  NSView *bar = (NSView *)(intptr_t)handle;
  if (!bar) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [bar isHidden]; });
  return (jboolean)!hidden;
}