// Web view — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

#import <WebKit/WebKit.h>

// ---------------------------------------------------------------------------
// Web view (WKWebView)
//
// The web view displays an HTML page. Two pieces shape the module:
//
//   * The value is the page's HTML, stored VERBATIM (an immutable NSString
//     copy) and echoed back unchanged — `html` round-trips exactly, the same
//     trick the image view and canvas use. WKWebView exposes no synchronous
//     "current HTML" accessor (its HTMLString is an async JavaScript eval), so
//     the bytes that came in are the bytes kept and returned.
//   * Writing the HTML also tells WebKit to load it (loadHTMLString:baseURL:,
//     fire-and-forget). In a running app AppKit/WebKit then render the page via
//     their own deferred, run-loop-driven machinery; under the test JVM (no run
//     loop) the load is simply queued and never proceeds, which is safe — the
//     value round-trip does not depend on it.
//
// WKWebView is an NSView, not an NSControl, so it has no native disabled state
// of its own; the enabled flag is therefore carried on the view subclass and
// round-tripped for contract uniformity (it has no rendering or interaction
// effect — a web view is the display half of the page). A web view carries no
// events of its own here: the page-load completion is an asynchronous,
// run-loop-driven notification that this bridge's synchronous, run-loop-free
// test model deliberately leaves out.
// ---------------------------------------------------------------------------

// The web view: a WKWebView that remembers the exact HTML it was given and
// carries its own enabled flag.
@interface OsuiWebView : WKWebView
{
}

/// The page's HTML, kept verbatim so `html` round-trips exactly.
@property(nonatomic, copy) NSString *html;

/// The enabled intent; a WKWebView has no native disabled state of its own.
@property(nonatomic) BOOL enabledFlag;

@end

@implementation OsuiWebView

// Releases the page HTML this view owns. The disposal module releases the
// view when the web view is disposed; the HTML goes with it.
- (void)dealloc {
  [_html release];
  [super dealloc];
}

@end

// ---------------------------------------------------------------------------
// Web view JNI functions
// ---------------------------------------------------------------------------
// The web view starts with no HTML; the page arrives right after creation
// (which is also how a later replacement arrives).
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nWebViewCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiWebView *webView = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      WKWebViewConfiguration *config = [[WKWebViewConfiguration alloc] init];
      webView = [[OsuiWebView alloc] initWithFrame:frame configuration:config];
      webView.enabledFlag = YES;   // an NSControl would default to enabled

      // The web view is attached directly (it is the page surface itself, not a
      // scrolling widget), so geometry and visibility apply to it itself.
      osui_attach_view(parentView, webView);
    }
  });
  return (jlong)(intptr_t)webView;
}

// Replaces the displayed page. `html` is the page's HTML; the original string
// is kept so `html` round-trips exactly, and WebKit is told to load it. An
// empty string clears the page. The jstring is read on this thread (the JNI env
// belongs to it) and converted to an immutable NSString, which is handed to the
// view on the main thread.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWebViewSetHtml(JNIEnv *env, jobject thiz,
    jlong handle, jstring html) {
  (void)thiz;
  osui_store_vm(env);
  OsuiWebView *webView = (OsuiWebView *)(intptr_t)handle;
  if (!webView) return;

  NSString *nsHtml = osui_nsstring(env, html, "");

  osui_on_main(^{
    @autoreleasepool {
      webView.html = nsHtml;
      // Fire-and-forget: in a running app WebKit renders the page via its own
      // deferred machinery; under the test JVM the load is queued and never
      // proceeds, which is safe (the value round-trip does not depend on it).
      [webView loadHTMLString:nsHtml baseURL:nil];
    }
  });
}

// Returns the page's current HTML — the exact string it was last given (an
// empty string when nothing is set). The string is read on the main thread
// (AppKit is not thread-safe) and copied here.
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nWebViewGetHtml(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  OsuiWebView *webView = (OsuiWebView *)(intptr_t)handle;
  __block NSString *html = @"";
  if (webView) {
    osui_on_main(^{ html = webView.html; });
  }
  if (!html) html = @"";
  return (*env)->NewStringUTF(env, [html UTF8String]);
}

// The enabled flag is carried on the view (a WKWebView has no native disabled
// state of its own).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWebViewSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  OsuiWebView *webView = (OsuiWebView *)(intptr_t)handle;
  if (!webView) return;
  osui_on_main(^{
    webView.enabledFlag = (BOOL)enabled;
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWebViewIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  OsuiWebView *webView = (OsuiWebView *)(intptr_t)handle;
  if (!webView) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = webView.enabledFlag; });
  return (jboolean)e;
}

// Visibility and geometry apply to the view itself (it is attached directly).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWebViewSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWebViewIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [view isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWebViewSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWebViewGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSView *view = (NSView *)(intptr_t)handle;
  if (view) {
    osui_on_main(^{ frame = [view frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}