// Text area — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Text area (multi-line editable input)
//
// An NSTextView embedded in an NSScrollView — the standard AppKit arrangement
// for a scrollable multi-line editor. The native handle is the text view
// itself (the object that holds the text); the enclosing scroll view is the
// widget the user actually sees, so geometry and visibility are applied to
// it. The observer below keeps both.
//
// Text-change events arrive through the NSTextViewDelegate `textDidChange:`
// hook, which AppKit fires while the user types or pastes. A programmatic
// `setString:` does NOT fire it (verified against the SDK headers and a
// standalone probe), so programmatic writes stay silent — the same contract
// the text field keeps.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiTextTarget and
// OsuiCheckTarget), so it outlives the area it observes.
// ---------------------------------------------------------------------------

@interface OsuiTextAreaTarget : NSObject <NSTextViewDelegate>
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h value:(NSString *)v;

// The scroll view the text view is embedded in. Geometry and visibility are
// applied to it; retained for the area's lifetime.
@property(nonatomic, retain) NSScrollView *scrollView;

// User intent for the two independent switches. NSTextView has no enabled
// switch of its own, so the applied editable/selectable state is
// `userEnabled && userEditable`.
@property(nonatomic) BOOL userEnabled;
@property(nonatomic) BOOL userEditable;

// Keeps the remembered value in step with the control after a programmatic
// write, which must NOT be reported as a user edit.
@property(nonatomic, copy) NSString *lastValue;
@end

@implementation OsuiTextAreaTarget

-(instancetype)initWithHandle:(jlong)h value:(NSString *)v {
  if (self = [super init]) {
    self->handle = h;
    self.userEnabled = YES;
    self.userEditable = YES;
    self.lastValue = v;   // `copy` property: retained for the area's lifetime
  }
  return self;
}

// Releases what the target owns: the remembered value and the enclosing scroll
// view. The disposal module releases the target when the text area is
// disposed; the scroll view — what the parent actually holds — goes with it.
-(void)dealloc {
  [_scrollView release];
  [_lastValue release];
  [super dealloc];
}

// AppKit calls this while the user types or pastes into the observed area.
-(void)textDidChange:(NSNotification *)note {
  NSTextView *view = (NSTextView *)note.object;
  if (!view) return;
  @autoreleasepool {
    NSString *current = [view string] ?: @"";
    // The `lastValue` setter below releases the value it replaces, so `previous`
    // must not be a bare pointer to the ivar: keep a reference that survives for
    // the duration of the fire. Otherwise `previous` dangles and
    // osui_fire_text_change would message freed memory — the crash seen when the
    // user first types into the area.
    NSString *previous = self.lastValue ? [[self.lastValue copy] autorelease] : @"";
    self.lastValue = current;
    osui_fire_text_change(self->handle, previous, current);
  }
}

@end

// The observer for the text area with the given handle, or NULL. Must be
// called on the main thread (the dictionary is main-thread only), which is
// always the case inside an osui_on_main block.
static OsuiTextAreaTarget *osui_area_target(jlong handle) {
  if (!g_areaTargets) return NULL;
  OsuiTextAreaTarget *t = g_areaTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiTextAreaTarget class]] ? t : NULL;
}

// Re-applies the two intent flags to the control: an area is editable and
// selectable only while both switches are on.
static void osui_area_apply_flags(NSTextView *view, OsuiTextAreaTarget *t) {
  if (!view || !t) return;
  BOOL on = (t.userEnabled && t.userEditable) ? YES : NO;
  [view setEditable:on];
  [view setSelectable:on];
}

// ---------------------------------------------------------------------------
// Text area JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTextAreaCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  id parentView = (id)(intptr_t)parent;
  __block NSTextView *view = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      view = [[NSTextView alloc] initWithFrame:frame];
      [view setString:nsText];
      [view setEditable:YES];
      [view setSelectable:YES];
      // Grow downward with the content so the scroller can appear, and wrap
      // lines to the visible width — the behaviour a text area is expected
      // to have on every OS.
      [view setVerticallyResizable:YES];
      [view setHorizontallyResizable:NO];
      NSTextContainer *container = [view textContainer];
      if (container) [container setWidthTracksTextView:YES];

      OsuiTextAreaTarget *target = [[OsuiTextAreaTarget alloc]
          initWithHandle:(jlong)(intptr_t)view value:nsText];

      // The scroll view is the widget the user sees: a bezel border plus a
      // vertical scroller that becomes useful once the text outgrows the
      // frame. Geometry and visibility are applied to it.
      NSScrollView *scroll = [[NSScrollView alloc] initWithFrame:frame];
      [scroll setDocumentView:view];
      [scroll setHasVerticalScroller:YES];
      [scroll setHasHorizontalScroller:NO];
      [scroll setBorderType:NSBezelBorder];
      target.scrollView = scroll;
      [view setDelegate:target];

      if (!g_areaTargets) g_areaTargets = [[NSMutableDictionary alloc] init];
      g_areaTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)view]] = target;

      osui_attach_view(parentView, scroll);
    }
  });
  return (jlong)(intptr_t)view;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [view setString:nsText];
    // A programmatic write is not a user edit, but the remembered value still
    // has to follow the control or the next edit would report a stale "old".
    OsuiTextAreaTarget *t = osui_area_target(handle);
    if (t) t.lastValue = nsText;
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nTextAreaGetText(JNIEnv *env, jobject thiz,
    jlong handle) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  __block NSString *t = @"";
  if (view) {
    osui_on_main(^{ t = [view string]; });
  }
  if (!t) t = @"";
  return (*env)->NewStringUTF(env, [t UTF8String]);
}

// An NSTextView has no enabled switch of its own, so `enabled` is the user
// intent remembered on the observer; the applied editable/selectable state
// follows it (see osui_area_apply_flags).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    OsuiTextAreaTarget *t = osui_area_target(handle);
    if (!t) return;
    t.userEnabled = (enabled ? YES : NO);
    osui_area_apply_flags(view, t);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextAreaIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiTextAreaTarget *t = osui_area_target(handle);
    e = t ? t.userEnabled : YES;
  });
  return (jboolean)e;
}

// Visibility is applied to the scroll view: it is the widget on screen, so
// hiding it hides the bezel and the text together.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  if (!handle) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTextAreaTarget *t = osui_area_target(handle);
      if (t && t.scrollView) {
        [t.scrollView setHidden:!(BOOL)visible];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextAreaIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  __block BOOL hidden = YES;
  osui_on_main(^{
    OsuiTextAreaTarget *t = osui_area_target(handle);
    hidden = (t && t.scrollView) ? [t.scrollView isHidden] : YES;
  });
  return (jboolean)!hidden;
}

// Geometry is applied to the scroll view; the text view inside it resizes
// with the clip view.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  osui_on_main(^{
    @autoreleasepool {
      OsuiTextAreaTarget *t = osui_area_target(handle);
      if (t && t.scrollView) {
        [t.scrollView setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
      }
    }
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  osui_on_main(^{
    OsuiTextAreaTarget *t = osui_area_target(handle);
    if (t && t.scrollView) frame = [t.scrollView frame];
  });

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetEditable(JNIEnv *env, jobject thiz,
    jlong handle, jboolean editable) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    OsuiTextAreaTarget *t = osui_area_target(handle);
    if (!t) return;
    t.userEditable = (editable ? YES : NO);
    osui_area_apply_flags(view, t);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextAreaIsEditable(JNIEnv *env,
    jobject thiz, jlong handle) {
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return JNI_FALSE;
  __block BOOL e = NO;
  osui_on_main(^{ e = [view isEditable]; });
  return (jboolean)e;
}

// ---------------------------------------------------------------------------
// Text area: Scala text-change callback registration
// ---------------------------------------------------------------------------
// Shares the text field's registration table and TextChangeCallback
// contract: an area reports the same ValueChangeEvent, so both route through
// the same dispatch. At most one registration per native handle; a NULL
// callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetTextChangeCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_textCount; i++) {
    if (g_texts[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
      if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
      if (slot != g_textCount - 1) g_texts[slot] = g_texts[g_textCount - 1];
      memset(&g_texts[g_textCount - 1], 0, sizeof(OsuiTextReg));
      g_textCount--;
    }
  } else {
    if (slot < 0) {
      if (g_textCount == g_textCap) {
        int newCap = g_textCap ? g_textCap * 2 : 16;
        OsuiTextReg *grown = (OsuiTextReg *)realloc(g_texts,
            (size_t)newCap * sizeof(OsuiTextReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_texts   = grown;
        g_textCap = newCap;
      }
      slot = g_textCount++;
      memset(&g_texts[slot], 0, sizeof(OsuiTextReg));
    }
    if (g_texts[slot].callback) (*env)->DeleteGlobalRef(env, g_texts[slot].callback);
    if (g_texts[slot].cls)      (*env)->DeleteGlobalRef(env, g_texts[slot].cls);
    g_texts[slot].handle   = handle;
    g_texts[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_texts[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: replace the area's contents and report it as a user edit.
//
// Typing into an area requires a live event loop and a keyboard focus, which
// the synchronous JNI tests do not have. This drives the same Scala callback
// the real typing path reaches, with the same old/new values, so the
// registration and dispatch logic is genuinely exercised.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextAreaEdit(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  NSView *view = (NSView *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      NSTextView *area = (NSTextView *)view;
      if (!area) return;
      OsuiTextAreaTarget *target = osui_area_target(handle);
      // The `lastValue` setter below releases the value it replaces, so
      // `previous` must not be a bare pointer to the ivar: keep a reference
      // that survives for the duration of the fire (the same rule the typing
      // observers follow), or `previous` dangles and
      // osui_fire_text_change would message freed memory.
      NSString *previous = (target && target.lastValue)
          ? [[target.lastValue copy] autorelease] : @"";
      [area setString:nsText];
      if (target) target.lastValue = nsText;
      osui_fire_text_change(handle, previous, nsText);
    }
  });
}

// ---------------------------------------------------------------------------
// Test helper: insert text through AppKit's real editing entry point.
//
// nSimulateTextAreaEdit replaces the contents and fires the Scala callback
// directly, which BYPASSES the NSTextViewDelegate hook. This instead calls
// insertText: — the same entry point the keyboard uses — so the real
// textDidChange: path (and the old/new value handling around it) is genuinely
// exercised by the test suite for the first time.
//
// Note: the use-after-free this was added around is not reliably reproducible
// from a test — a freed block that happens not to be reused reads back the
// stale value — so this guards the real path's behaviour, not the UAF itself.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextAreaType(JNIEnv *env, jobject thiz,
    jlong handle, jstring text) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsText = osui_nsstring(env, text, "");
  NSView *view = (NSView *)(intptr_t)handle;
  osui_on_main(^{
    @autoreleasepool {
      NSTextView *area = (NSTextView *)view;
      if (!area) return;
      // Append at the end, exactly as typing would.
      NSRange end = NSMakeRange([[area string] length], 0);
      [area insertText:nsText replacementRange:end];
    }
  });
}

