// Text area — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// The text view itself, subclassed for one reason only: to report key events.
// An editor built on the area (key bindings, an autocomplete trigger) listens
// to the keys pressed while it has focus, so the view reports every press and
// release before handing the event to NSTextView's normal editing behaviour —
// `[super keyDown:]` / `[super keyUp:]` run untouched. The handle IS the view
// pointer (like every other widget's native handle), so this is a cast, not a
// lookup; the modifiers ride as the osui.common.KeyModifiers bits the shared
// helper maps the toolkit's flags onto.
@interface OsuiTextAreaView : NSTextView
@end

@implementation OsuiTextAreaView

- (void)keyDown:(NSEvent *)event {
  jlong handle = (jlong)(intptr_t)self;
  NSString *chars = [event characters] ?: @"";
  osui_fire_key(handle, chars, (jint)[event keyCode],
      osui_key_modifiers([event modifierFlags]), JNI_TRUE);
  [super keyDown:event];
}

- (void)keyUp:(NSEvent *)event {
  jlong handle = (jlong)(intptr_t)self;
  NSString *chars = [event characters] ?: @"";
  osui_fire_key(handle, chars, (jint)[event keyCode],
      osui_key_modifiers([event modifierFlags]), JNI_FALSE);
  [super keyUp:event];
}

@end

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
// the text field keeps. An `insertText:` insertion is NOT a programmatic
// write: it goes through the real editing pipeline and is reported.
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

// The surface palette the area draws with: the document background and the
// default text colour a theme wrote. Nil until one is written. Clearing a
// highlight restores the foreground rather than the toolkit's fixed default
// (see nTextAreaClearHighlighting). Released with the target (no ARC).
@property(nonatomic, retain) NSColor *paletteBackground;
@property(nonatomic, retain) NSColor *paletteForeground;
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

// Releases what the target owns: the remembered value, the enclosing scroll
// view and the palette colours. The disposal module releases the target when
// the text area is disposed; the scroll view — what the parent actually
// holds — goes with it.
-(void)dealloc {
  [_scrollView release];
  [_lastValue release];
  [_paletteBackground release];
  [_paletteForeground release];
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

// Resolves an NSColor into 4 sRGB components (red, green, blue, alpha) written
// into `out`. A colour that cannot be converted — or no colour at all — reads
// as opaque black, so the caller's buffer is always fully written. Must be
// called on the main thread, where the colour objects live.
static void osui_color_components(NSColor *color, jdouble out[4]) {
  out[0] = 0; out[1] = 0; out[2] = 0; out[3] = 1;
  if (!color) return;
  NSColor *srgb = [color colorUsingColorSpace:[NSColorSpace sRGBColorSpace]];
  if (!srgb) return;
  CGFloat r = 0, g = 0, b = 0, a = 1;
  [srgb getRed:&r green:&g blue:&b alpha:&a];
  out[0] = (jdouble)r;
  out[1] = (jdouble)g;
  out[2] = (jdouble)b;
  out[3] = (jdouble)a;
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
      view = [[OsuiTextAreaView alloc] initWithFrame:frame];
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
    // setString: replaced the document without attributes: give it the
    // palette's default drawing, so the new text is not drawn in the
    // toolkit's fixed default either.
    if (t && t.paletteForeground) {
      NSUInteger len = [nsText length];
      NSTextStorage *storage = [view textStorage];
      if (len > 0 && storage) {
        NSMutableDictionary *attrs = [NSMutableDictionary dictionary];
        attrs[NSFontAttributeName] = [view font] ?: [NSFont systemFontOfSize:0];
        attrs[NSForegroundColorAttributeName] = t.paletteForeground;
        [storage setAttributes:attrs range:NSMakeRange(0, len)];
      }
    }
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
// Text area: selection, insertion, caret and highlighting
// ---------------------------------------------------------------------------
// The editing surface an editor built on the area needs. The selection rides
// as a half-open {start, end} pair of character offsets; insertion goes
// through AppKit's real `insertText:` entry point so the text-change path
// reports it; the caret rect is reported in screen coordinates so a popup can
// position itself next to the caret; highlighting applies display attributes
// to a character range without touching the text.

// Writes {start, end} of the current selection into the supplied 2-element
// int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetSelection(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 2) return;

  NSTextView *view = (NSTextView *)(intptr_t)handle;
  __block NSRange sel = NSMakeRange(0, 0);
  if (view) {
    osui_on_main(^{ sel = [view selectedRange]; });
  }

  jint buf[2];
  buf[0] = (jint)sel.location;
  buf[1] = (jint)(sel.location + sel.length);
  (*env)->SetIntArrayRegion(env, out, 0, 2, buf);
}

// Moves the selection to [start, end) and scrolls it into view. Out-of-range
// values are clamped to the document, so a caller can never wedge the view
// with an offset it cannot hold.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetSelection(JNIEnv *env,
    jobject thiz, jlong handle, jint start, jint end) {
  (void)thiz;
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    @autoreleasepool {
      NSUInteger len = [[view string] length];
      NSUInteger s = (start < 0) ? 0 : (NSUInteger)start;
      NSUInteger e = (end < 0) ? 0 : (NSUInteger)end;
      if (s > len) s = len;
      if (e > len) e = len;
      NSRange sel = NSMakeRange(s, e - s);
      [view setSelectedRange:sel];
      [view scrollRangeToVisible:sel];
    }
  });
}

// Inserts text at the caret, replacing the selection when there is one — the
// same edit a paste carries out. This is AppKit's real editing entry point,
// so the insertion goes through the textDidChange: pipeline and is reported
// like any other edit (unlike a programmatic setString:).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaInsertText(JNIEnv *env,
    jobject thiz, jlong handle, jstring text) {
  (void)thiz;
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  NSString *nsText = osui_nsstring(env, text, "");
  osui_on_main(^{
    [view insertText:nsText replacementRange:[view selectedRange]];
  });
}

// Writes the caret's screen rectangle {x, y, width, height} into the supplied
// 4-element int array. The caret sits at the selection's end; the rect is the
// first logical rectangle of that character range, which the SDK documents as
// screen coordinates — exactly what a popup positioning itself next to the
// caret needs. The size can be negative when the text flows to the left, so
// the rect is normalised to positive extents. A zero rectangle means the caret
// has no layout to report (no window, or no text yet).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetCaretRect(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  NSTextView *view = (NSTextView *)(intptr_t)handle;
  __block NSRect rect = NSZeroRect;
  if (view) {
    osui_on_main(^{
      @autoreleasepool {
        NSRange sel = [view selectedRange];
        NSRect r = [view firstRectForCharacterRange:sel actualRange:NULL];
        if (r.size.width < 0) { r.origin.x += r.size.width; r.size.width = -r.size.width; }
        if (r.size.height < 0) { r.origin.y += r.size.height; r.size.height = -r.size.height; }
        rect = r;
      }
    });
  }

  jint buf[4];
  buf[0] = (jint)rect.origin.x;
  buf[1] = (jint)rect.origin.y;
  buf[2] = (jint)rect.size.width;
  buf[3] = (jint)rect.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// Applies display attributes to the character range [from, from + length):
// the foreground colour is always applied, the background only when `bg`
// holds 4 components with a positive alpha, and bold / italic derive the
// matching font traits from the area's own font. The text itself is untouched
// and no event fires — highlighting is presentation only.
//
// The colour arrays are read off the JNI boundary before hopping to the main
// queue: they are JVM memory, only safe to read on the calling thread. The
// components ride into the block as plain scalars (a C array cannot be
// captured by one), and the range is clamped against the document on the main
// thread, where the text storage lives.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaHighlightRange(JNIEnv *env,
    jobject thiz, jlong handle, jint from, jint length, jdoubleArray fg,
    jdoubleArray bg, jboolean bold, jboolean italic) {
  (void)thiz;
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;

  // Read the colours up front (see above); an absent or short array reads as
  // "no colour".
  jboolean hasFg = (fg != NULL) && ((*env)->GetArrayLength(env, fg) >= 4);
  jboolean hasBg = (bg != NULL) && ((*env)->GetArrayLength(env, bg) >= 4);
  jdouble fgR = 0, fgG = 0, fgB = 0, fgA = 1;
  jdouble bgR = 0, bgG = 0, bgB = 0, bgA = 1;
  if (hasFg) {
    jdouble tmp[4];
    (*env)->GetDoubleArrayRegion(env, fg, 0, 4, tmp);
    fgR = tmp[0]; fgG = tmp[1]; fgB = tmp[2]; fgA = tmp[3];
  }
  if (hasBg) {
    jdouble tmp[4];
    (*env)->GetDoubleArrayRegion(env, bg, 0, 4, tmp);
    bgR = tmp[0]; bgG = tmp[1]; bgB = tmp[2]; bgA = tmp[3];
  }
  // Clamp the negative side of the range here, off the main queue; the upper
  // clamp needs the document length, which only the main thread can read.
  jint start = (from < 0) ? 0 : from;
  jint count = (length < 0) ? 0 : length;

  osui_on_main(^{
    @autoreleasepool {
      NSTextStorage *storage = [view textStorage];
      if (!storage) return;
      NSUInteger len = [storage length];
      if ((NSUInteger)start > len) return;
      NSUInteger end = ((NSUInteger)start + (NSUInteger)count > len)
                           ? len
                           : (NSUInteger)start + (NSUInteger)count;
      if (end <= (NSUInteger)start) return;   // empty (or fully clamped) range
      NSRange range = NSMakeRange((NSUInteger)start, end - (NSUInteger)start);

      NSMutableDictionary *attrs = [NSMutableDictionary dictionary];
      attrs[NSForegroundColorAttributeName] =
          [NSColor colorWithSRGBRed:fgR green:fgG blue:fgB alpha:fgA];
      if (hasBg && bgA > 0) {
        attrs[NSBackgroundColorAttributeName] =
            [NSColor colorWithSRGBRed:bgR green:bgG blue:bgB alpha:bgA];
      }
      // Keep the area's own font on the range — an attribute write replaces
      // every attribute in it — deriving the bold / italic traits when asked.
      NSFont *font = [view font] ?: [NSFont systemFontOfSize:0];
      if (bold) {
        font = [[NSFontManager sharedFontManager] convertFont:font
                                                  toHaveTrait:NSBoldFontMask];
      }
      if (italic) {
        font = [[NSFontManager sharedFontManager] convertFont:font
                                                  toHaveTrait:NSItalicFontMask];
      }
      attrs[NSFontAttributeName] = font;

      [storage setAttributes:attrs range:range];
    }
  });
}

// Drops the display attributes from the character range [from, from + length),
// restoring the area's default drawing: an attribute write replaces every
// attribute in the range, so writing the area's own font alone drops any
// foreground / background a highlight left. The text itself is untouched and
// no event fires — clearing is presentation only, the counterpart of the
// highlighting above. The range is clamped against the document like there.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaClearHighlighting(JNIEnv *env,
    jobject thiz, jlong handle, jint from, jint length) {
  (void)env;
  (void)thiz;
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;

  // Clamp the negative side here, off the main queue; the upper clamp needs
  // the document length, which only the main thread can read.
  jint start = (from < 0) ? 0 : from;
  jint count = (length < 0) ? 0 : length;

  osui_on_main(^{
    @autoreleasepool {
      NSTextStorage *storage = [view textStorage];
      if (!storage) return;
      NSUInteger len = [storage length];
      if ((NSUInteger)start > len) return;
      NSUInteger end = ((NSUInteger)start + (NSUInteger)count > len)
                           ? len
                           : (NSUInteger)start + (NSUInteger)count;
      if (end <= (NSUInteger)start) return;   // empty (or fully clamped) range
      NSRange range = NSMakeRange((NSUInteger)start, end - (NSUInteger)start);

      NSMutableDictionary *attrs = [NSMutableDictionary dictionary];
      attrs[NSFontAttributeName] = [view font] ?: [NSFont systemFontOfSize:0];
      // The palette IS the area's default drawing: a cleared range restores
      // it rather than the toolkit's fixed default.
      OsuiTextAreaTarget *t = osui_area_target(handle);
      if (t && t.paletteForeground) {
        attrs[NSForegroundColorAttributeName] = t.paletteForeground;
      }
      [storage setAttributes:attrs range:range];
    }
  });
}

// ---------------------------------------------------------------------------
// Text area: surface palette — the area's own drawing colours
// ---------------------------------------------------------------------------
// The document background and the default text colour a theme sets so the
// area is legible on the surface it sits on. Both are remembered on the
// observer, which is what makes clearing a highlight restore the palette's
// foreground (above) rather than the toolkit's fixed default.

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetBackground(JNIEnv *env,
    jobject thiz, jlong handle, jdouble red, jdouble green, jdouble blue,
    jdouble alpha) {
  (void)env;
  (void)thiz;
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTextAreaTarget *t = osui_area_target(handle);
      if (!t) return;
      NSColor *color = [NSColor colorWithSRGBRed:red green:green blue:blue alpha:alpha];
      // The retain setter releases the colour it replaces; the created colour
      // is autoreleased, so the property's retain is the only one kept.
      t.paletteBackground = color;
      [view setBackgroundColor:color];
      [view setDrawsBackground:YES];
    }
  });
}

// The palette background when one was written, else the area's current
// background resolved to sRGB components (no palette: white — the document
// default — is the honest fallback).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetBackground(JNIEnv *env,
    jobject thiz, jlong handle, jdoubleArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  NSTextView *view = (NSTextView *)(intptr_t)handle;
  __block NSColor *color = nil;
  if (view) {
    osui_on_main(^{
      OsuiTextAreaTarget *t = osui_area_target(handle);
      color = (t && t.paletteBackground) ? t.paletteBackground : [view backgroundColor];
    });
  }
  jdouble comps[4] = {1, 1, 1, 1};
  if (color) osui_color_components(color, comps);
  (*env)->SetDoubleArrayRegion(env, out, 0, 4, comps);
}

// Sets the default text colour: re-colours the whole document — every
// character without a highlight of its own draws in it — and the text typed
// from now on takes it through the view's typing attributes.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetForeground(JNIEnv *env,
    jobject thiz, jlong handle, jdouble red, jdouble green, jdouble blue,
    jdouble alpha) {
  (void)env;
  (void)thiz;
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTextAreaTarget *t = osui_area_target(handle);
      if (!t) return;
      NSColor *color = [NSColor colorWithSRGBRed:red green:green blue:blue alpha:alpha];
      t.paletteForeground = color;

      NSTextStorage *storage = [view textStorage];
      NSUInteger len = [storage length];
      if (len > 0) {
        NSMutableDictionary *attrs = [NSMutableDictionary dictionary];
        attrs[NSFontAttributeName] = [view font] ?: [NSFont systemFontOfSize:0];
        attrs[NSForegroundColorAttributeName] = color;
        [storage setAttributes:attrs range:NSMakeRange(0, len)];
      }
      // Text typed from now on takes the palette colour too.
      NSMutableDictionary *typing = [NSMutableDictionary dictionary];
      typing[NSFontAttributeName] = [view font] ?: [NSFont systemFontOfSize:0];
      typing[NSForegroundColorAttributeName] = color;
      [view setTypingAttributes:typing];
    }
  });
}

// The palette foreground when one was written, else the colour text typed
// from now on would take, else opaque black — the toolkit's fixed default
// drawing, which is what an area with no palette of its own reads as.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetForeground(JNIEnv *env,
    jobject thiz, jlong handle, jdoubleArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  NSTextView *view = (NSTextView *)(intptr_t)handle;
  __block NSColor *color = nil;
  if (view) {
    osui_on_main(^{
      OsuiTextAreaTarget *t = osui_area_target(handle);
      color = t.paletteForeground;
      if (!color) {
        color = [[view typingAttributes] objectForKey:NSForegroundColorAttributeName];
      }
    });
  }
  jdouble comps[4] = {0, 0, 0, 1};
  if (color) osui_color_components(color, comps);
  (*env)->SetDoubleArrayRegion(env, out, 0, 4, comps);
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
// Text area: Scala key callback registration
// ---------------------------------------------------------------------------
// Shares the keyboard's registration table and KeyCallback contract: a text
// area reports the same KeyEvent, so both route through the same dispatch (the
// fire dispatcher picks the down or the up method from the event's
// direction). At most one registration per native handle; a NULL callback
// removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetKeyCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_keyCount; i++) {
    if (g_keys[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_keys[slot].callback) (*env)->DeleteGlobalRef(env, g_keys[slot].callback);
      if (g_keys[slot].cls)      (*env)->DeleteGlobalRef(env, g_keys[slot].cls);
      if (slot != g_keyCount - 1) g_keys[slot] = g_keys[g_keyCount - 1];
      memset(&g_keys[g_keyCount - 1], 0, sizeof(OsuiKeyReg));
      g_keyCount--;
    }
  } else {
    if (slot < 0) {
      if (g_keyCount == g_keyCap) {
        int newCap = g_keyCap ? g_keyCap * 2 : 16;
        OsuiKeyReg *grown = (OsuiKeyReg *)realloc(g_keys,
            (size_t)newCap * sizeof(OsuiKeyReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_keys    = grown;
        g_keyCap  = newCap;
      }
      slot = g_keyCount++;
      memset(&g_keys[slot], 0, sizeof(OsuiKeyReg));
    }
    if (g_keys[slot].callback) (*env)->DeleteGlobalRef(env, g_keys[slot].callback);
    if (g_keys[slot].cls)      (*env)->DeleteGlobalRef(env, g_keys[slot].cls);
    g_keys[slot].handle   = handle;
    g_keys[slot].callback = (*env)->NewGlobalRef(env, callback);
    // Remember the runtime class so method lookup is never ambiguous.
    g_keys[slot].cls = (jclass)(*env)->NewGlobalRef(env,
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

// ---------------------------------------------------------------------------
// Test helpers: press / release a key on a text area as if the user did.
//
// Each synthesises a real NSEvent and invokes the view's keyDown:/keyUp:
// directly (the same probe-verified path the keyboard's helpers use: the
// handler fires synchronously with no run loop and no key window), so the
// OsuiTextAreaView override — extraction and dispatch included — is exercised
// rather than bypassed, and the text view's own editing behaviour still runs
// after the report.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextAreaKeyDown(JNIEnv *env,
    jobject thiz, jlong handle, jstring key, jint keyCode, jint modifiers) {
  (void)thiz;
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  NSString *nsKey = osui_nsstring(env, key, "");
  NSEventModifierFlags cocoaMods = osui_cocoa_modifiers(modifiers);
  osui_on_main(^{
    @autoreleasepool {
      NSEvent *event = [NSEvent keyEventWithType:NSEventTypeKeyDown
                                        location:NSMakePoint(0, 0)
                                   modifierFlags:cocoaMods
                                       timestamp:[NSDate timeIntervalSinceReferenceDate]
                                    windowNumber:0
                                          context:nil
                                       characters:nsKey
                           charactersIgnoringModifiers:nsKey
                                         isARepeat:NO
                                            keyCode:(unsigned short)keyCode];
      [view keyDown:event];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextAreaKeyUp(JNIEnv *env,
    jobject thiz, jlong handle, jstring key, jint keyCode, jint modifiers) {
  (void)thiz;
  NSTextView *view = (NSTextView *)(intptr_t)handle;
  if (!view) return;
  NSString *nsKey = osui_nsstring(env, key, "");
  NSEventModifierFlags cocoaMods = osui_cocoa_modifiers(modifiers);
  osui_on_main(^{
    @autoreleasepool {
      NSEvent *event = [NSEvent keyEventWithType:NSEventTypeKeyUp
                                        location:NSMakePoint(0, 0)
                                   modifierFlags:cocoaMods
                                       timestamp:[NSDate timeIntervalSinceReferenceDate]
                                    windowNumber:0
                                          context:nil
                                       characters:nsKey
                           charactersIgnoringModifiers:nsKey
                                         isARepeat:NO
                                            keyCode:(unsigned short)keyCode];
      [view keyUp:event];
    }
  });
}

