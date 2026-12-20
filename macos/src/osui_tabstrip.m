// Tab strip — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Tab strip (NSTabView)
//
// A tab strip shows one tab at a time; the user picks a tab and the pick fires
// the Scala selection callback. Two pieces shape the module:
//
//   * The delegate below is the tab strip's NSTabViewDelegate. AppKit drives
//     `tabView:didSelectTabViewItem:` for EVERY selection — a user pick AND a
//     programmatic `selectTabViewItemAtIndex:` alike (verified with a
//     standalone probe) — so the delegate stays silent while the bridge makes a
//     programmatic change (the `suppressEvent` flag). Programmatic writes must
//     not fire events, the same contract every other stateful widget follows.
//     A re-pick of the already-selected tab does NOT re-fire the delegate
//     (also probe-verified), matching the list box's dedupe behaviour.
//   * The NSTabView is an NSView, not an NSControl, so it has no native
//     disabled state of its own; the enabled flag is therefore remembered on
//     the target and round-tripped (the same trick the panel, stack and web
//     view use for their switches).
//
// `selectTabViewItemAtIndex:` RAISES an NSRangeException for an out-of-range
// index (probe-verified), so every entry point guards the index before calling
// it, exactly as the list box does.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the tab strip
// it serves. The tab view holds its delegate as a weak `assign` reference, so
// the never-released target is what keeps the delegate alive.
// ---------------------------------------------------------------------------

@interface OsuiTabStripTarget : NSObject <NSTabViewDelegate>
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The user's enabled intent; the tab view has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;
/// Set while the bridge makes a programmatic selection, so the delegate stays
/// silent for it.
@property(nonatomic) BOOL suppressEvent;
@end

@implementation OsuiTabStripTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _userEnabled = YES;
    _suppressEvent = NO;
  }
  return self;
}

// --- delegate: the user picked a tab ---------------------------------------
// AppKit drives this for a user pick AND a programmatic selection alike, so the
// suppressEvent flag keeps a programmatic write silent. The index is read off
// the picked item; a re-pick of the already-selected tab never reaches here.
- (void)tabView:(NSTabView *)tabView didSelectTabViewItem:(NSTabViewItem *)item {
  if (self.suppressEvent) return;
  if (![tabView isKindOfClass:[NSTabView class]]) return;
  if ((jlong)(intptr_t)tabView != self->handle) return;
  if (!item) return;
  NSInteger index = [tabView indexOfTabViewItem:item];
  if (index == NSNotFound) return;
  [tabView setNeedsDisplay:YES];
  @autoreleasepool {
    osui_fire_selection(self->handle, (jint)index);
  }
}

@end

@interface OsuiTabDragWriter : NSObject <NSPasteboardWriting>
- (instancetype)initWithPayload:(NSString *)payload;
@end

@implementation OsuiTabDragWriter {
  NSString *_payload;
}

- (instancetype)initWithPayload:(NSString *)payload {
  self = [super init];
  if (self) _payload = [payload copy];
  return self;
}

- (void)dealloc {
  [_payload release];
  [super dealloc];
}

- (NSArray<NSPasteboardType> *)writableTypes {
  return @[osui_surface_drag_type()];
}

- (NSArray<NSPasteboardType> *)writableTypesForPasteboard:(NSPasteboard *)pb {
  (void)pb;
  return @[osui_surface_drag_type()];
}

- (id)pasteboardPropertyListForType:(NSPasteboardType)type {
  return [type isEqualToString:osui_surface_drag_type()] ? _payload : nil;
}

@end

// ---------------------------------------------------------------------------
// The tab view accepts the first mouse
//
// A click that lands while the window is NOT its key (focused) window is
// consumed by window activation instead of reaching the view under the cursor,
// unless that view answers YES to `acceptsFirstMouse:`. NSTabView answers NO
// (the NSView default), so a tab click on a non-key window only activates the
// window — the clicked tab is never selected and never highlights. The app is
// often launched in the background (a terminal, an editor's integrated
// terminal), where macOS may refuse to activate the process, so the window is
// frequently not key and the FIRST tab click is swallowed; whether a click
// lands then depends only on the window's focus state, which reads as the click
// failing "randomly". Accepting the first mouse makes the tab view receive the
// click even when the window is not yet key — AppKit then makes the window key
// as a side effect — so a tab click always activates the tab it landed on.
// ---------------------------------------------------------------------------
static NSColor *osui_blend_colors(NSColor *background, NSColor *foreground, CGFloat fraction);

enum {
  OsuiVerticalAlignmentTop = 0,
  OsuiVerticalAlignmentCenter = 1,
  OsuiVerticalAlignmentBottom = 2
};

static NSRect osui_text_rect(NSRect frame, NSString *text, NSFont *font,
    jint alignment, BOOL isFlipped) {
  NSDictionary *attributes = @{NSFontAttributeName: font};
  CGFloat textHeight = [text sizeWithAttributes:attributes].height;
  CGFloat height = MIN(NSHeight(frame), textHeight);
  CGFloat y = NSMidY(frame) - height / 2.0;
  if (alignment == OsuiVerticalAlignmentTop) {
    y = isFlipped ? NSMinY(frame) : NSMaxY(frame) - height;
  } else if (alignment == OsuiVerticalAlignmentBottom) {
    y = isFlipped ? NSMaxY(frame) - height : NSMinY(frame);
  }
  return NSMakeRect(
      NSMinX(frame),
      y,
      NSWidth(frame),
      height
  );
}

@interface OsuiTabView : NSTabView <NSDraggingSource>
@property(nonatomic) BOOL showsCloseButtons;
@property(nonatomic) BOOL userEnabled;
@property(nonatomic) jint labelVerticalAlignment;
@property(nonatomic, copy) NSColor *headerBackground;
@property(nonatomic, copy) NSColor *headerForeground;
@property(nonatomic, copy) NSArray<NSString *> *dragPayloads;
@property (nonatomic, copy) NSString *draggingPayload;
@property(nonatomic) NSInteger pressedTabIndex;
@property(nonatomic) NSPoint pressedTabPoint;
- (NSRect)frameForTabAtIndex:(NSInteger)index;
@end

@implementation OsuiTabView

- (void)dealloc {
  [_headerBackground release];
  [_headerForeground release];
  [_dragPayloads release];
  [_draggingPayload release];
  [super dealloc];
}

- (NSRect)frameForTabAtIndex:(NSInteger)index {
  CGFloat x = 6.0;
  NSFont *font = [NSFont systemFontOfSize:13.0];
  NSDictionary *attributes = @{NSFontAttributeName: font};
  for (NSInteger i = 0; i < index; i++) {
    NSString *label = [[self tabViewItemAtIndex:i] label] ?: @"";
    CGFloat textWidth = [label sizeWithAttributes:attributes].width;
    x += MAX(60.0, MIN(220.0, textWidth + (self.showsCloseButtons ? 38.0 : 20.0))) + 2.0;
  }

  NSString *label = [[self tabViewItemAtIndex:index] label] ?: @"";
  CGFloat textWidth = [label sizeWithAttributes:attributes].width;
  CGFloat width = MAX(60.0, MIN(220.0,
      textWidth + (self.showsCloseButtons ? 38.0 : 20.0)));
  CGFloat height = MIN(22.0, NSHeight(self.bounds));
  return NSMakeRect(x, NSMidY(self.bounds) - height / 2.0, width, height);
}

- (void)drawRect:(NSRect)dirtyRect {
  if (!self.showsCloseButtons) {
    [super drawRect:dirtyRect];
    return;
  }

  NSColor *headerBackground = self.headerBackground ?: [NSColor controlBackgroundColor];
  NSColor *headerForeground = self.headerForeground ?: [NSColor labelColor];
  [headerBackground setFill];
  NSRectFill(self.bounds);

  [osui_blend_colors(headerBackground, headerForeground, 0.18) setFill];
  NSRectFill(NSMakeRect(NSMinX(self.bounds), NSMinY(self.bounds),
      NSWidth(self.bounds), 1.0));
  NSColor *selectedBackground = osui_blend_colors(headerBackground, headerForeground, 0.12);

  NSFont *font = [NSFont systemFontOfSize:13.0];
  NSFont *closeFont = [NSFont systemFontOfSize:12.0];
  for (NSInteger i = 0; i < self.numberOfTabViewItems; i++) {
    NSRect tabFrame = [self frameForTabAtIndex:i];
    BOOL selected = [self indexOfTabViewItem:[self selectedTabViewItem]] == i;
    if (selected) {
      [selectedBackground setFill];
      [[NSBezierPath bezierPathWithRoundedRect:tabFrame xRadius:5.0 yRadius:5.0] fill];
    }

    NSString *label = [[self tabViewItemAtIndex:i] label] ?: @"";
    NSDictionary *labelAttributes = @{
      NSFontAttributeName: font,
      NSForegroundColorAttributeName: headerForeground
    };
    CGFloat textWidth = NSWidth(tabFrame) - (self.showsCloseButtons ? 34.0 : 16.0);
    NSRect textFrame = NSMakeRect(NSMinX(tabFrame) + 8.0,
        NSMinY(tabFrame), MAX(0.0, textWidth), NSHeight(tabFrame));
    [label drawInRect:osui_text_rect(
        textFrame, label, font, self.labelVerticalAlignment, self.isFlipped)
        withAttributes:labelAttributes];

    if (self.showsCloseButtons) {
      NSDictionary *closeAttributes = @{
        NSFontAttributeName: closeFont,
        NSForegroundColorAttributeName: [headerForeground colorWithAlphaComponent:0.65]
      };
      NSRect closeFrame = NSMakeRect(NSMaxX(tabFrame) - 22.0,
          NSMinY(tabFrame), 16.0, NSHeight(tabFrame));
      NSString *closeLabel = @"×";
      [closeLabel drawInRect:osui_text_rect(
          closeFrame, closeLabel, closeFont, self.labelVerticalAlignment, self.isFlipped)
          withAttributes:closeAttributes];
    }
  }
}

// Deliver the click to the tab view even when the window is not key, so a tab
// pick is never swallowed by window activation.
- (BOOL)acceptsFirstMouse:(NSEvent *)event {
  (void)event;
  return YES;
}

// NSTabView may hit-test its private subviews instead of itself. Route hits
// within the strip to the tab view so its native mouse handler sees the pick.
// Include a 1-point edge tolerance because AppKit can report boundary clicks
// exactly at the frame edge, which NSPointInRect excludes.
- (NSView *)hitTest:(NSPoint)point {
  NSRect hitFrame = NSInsetRect(self.frame, 0.0, -1.0);
  return NSPointInRect(point, hitFrame) ? self : nil;
}

// A compact tab strip can clip the vertical part of NSTabView's native tab
// hit area. Keep AppKit's horizontal item boundaries, but extend each item's
// hit area through the strip's height.
- (void)mouseDown:(NSEvent *)event {
  self.pressedTabIndex = -1;
  NSPoint point = [self convertPoint:[event locationInWindow] fromView:nil];
  if (self.showsCloseButtons) {
    if (!self.userEnabled) return;
    for (NSInteger i = 0; i < self.numberOfTabViewItems; i++) {
      NSRect tabFrame = [self frameForTabAtIndex:i];
      if (!NSPointInRect(point, tabFrame)) continue;

      if (NSPointInRect(point, NSMakeRect(NSMaxX(tabFrame) - 26.0,
              NSMinY(tabFrame), 26.0, NSHeight(tabFrame)))) {
        [self selectTabViewItemAtIndex:i];
        osui_fire_click((jlong)(intptr_t)self);
      } else {
        self.pressedTabIndex = i;
        self.pressedTabPoint = point;
        [self selectTabViewItemAtIndex:i];
      }
      return;
    }
    return;
  }

  NSTabViewItem *item = [self tabViewItemAtPoint:point];
  if (!item) {
    NSRect bounds = self.bounds;
    for (CGFloat y = NSMinY(bounds); y < NSMaxY(bounds); y += 1.0) {
      item = [self tabViewItemAtPoint:NSMakePoint(point.x, y)];
      if (item) break;
    }
  }
  if (item) {
    [self selectTabViewItem:item];
    return;
  }
  [super mouseDown:event];
}

- (void)mouseDragged:(NSEvent *)event {
  NSInteger index = self.pressedTabIndex;
  if (!self.showsCloseButtons || !self.userEnabled ||
      [event windowNumber] == 0 ||
      index < 0 || index >= (NSInteger)self.dragPayloads.count) {
    return;
  }
  NSPoint point = [self convertPoint:[event locationInWindow] fromView:nil];
  // AppKit emits mouseDragged for tiny pointer jitter during a click. Keep a
  // real drag distance so selecting a tab cannot unexpectedly transfer it.
  CGFloat dx = point.x - self.pressedTabPoint.x;
  CGFloat dy = point.y - self.pressedTabPoint.y;
  if (dx * dx + dy * dy < 25.0) return;
  self.pressedTabIndex = -1;
  NSString *payload = self.dragPayloads[(NSUInteger)index];
  if (payload.length == 0) return;
  self.draggingPayload = payload;

  OsuiTabDragWriter *writer = [[OsuiTabDragWriter alloc] initWithPayload:payload];
  NSDraggingItem *item = [[NSDraggingItem alloc] initWithPasteboardWriter:writer];
  [item setDraggingFrame:[self frameForTabAtIndex:index] contents:nil];
  [self beginDraggingSessionWithItems:@[item] event:event source:self];
  [writer release];
  [item release];
}

- (NSDragOperation)draggingSession:(NSDraggingSession *)session
    sourceOperationMaskForDraggingContext:(NSDraggingContext)context {
  return NSDragOperationMove;
}

- (void)draggingSession:(NSDraggingSession *)session
    endedAtPoint:(NSPoint)screenPoint
       operation:(NSDragOperation)operation {
  if (operation == NSDragOperationNone) {
    BOOL inside = NO;
    for (NSWindow *window in [NSApp windows]) {
      if (NSPointInRect(screenPoint, [window frame])) {
        inside = YES;
        break;
      }
    }
    if (!inside) osui_fire_surface_drag_end((jlong)(intptr_t)self, self.draggingPayload);
  }
}

@end

static NSColor *osui_blend_colors(NSColor *background, NSColor *foreground, CGFloat fraction) {
  NSColor *bg = [background colorUsingColorSpace:[NSColorSpace sRGBColorSpace]];
  NSColor *fg = [foreground colorUsingColorSpace:[NSColorSpace sRGBColorSpace]];
  if (!bg || !fg) return background;

  CGFloat br, bgc, bb, ba, fr, fgc, fb, fa;
  [bg getRed:&br green:&bgc blue:&bb alpha:&ba];
  [fg getRed:&fr green:&fgc blue:&fb alpha:&fa];
  return [NSColor colorWithSRGBRed:br * (1.0 - fraction) + fr * fraction
                             green:bgc * (1.0 - fraction) + fgc * fraction
                              blue:bb * (1.0 - fraction) + fb * fraction
                             alpha:ba];
}

// The target for the tab strip with the given handle, or NULL. Must be called
// on the main thread (the dictionary is main-thread only), which is always
// the case inside an osui_on_main block.
static OsuiTabStripTarget *osui_tab_target(jlong handle) {
  if (!g_tabTargets) return NULL;
  OsuiTabStripTarget *t = g_tabTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiTabStripTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Tab strip JNI functions
// ---------------------------------------------------------------------------
// The tab strip starts with no tabs; the tabs arrive right after creation
// (which is also how a later replacement arrives).
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTabStripCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiTabView *tabView = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      tabView = [[OsuiTabView alloc] initWithFrame:frame];
      tabView.showsCloseButtons = NO;
      tabView.userEnabled = YES;
      tabView.labelVerticalAlignment = OsuiVerticalAlignmentCenter;
      tabView.headerBackground = [NSColor controlBackgroundColor];
      tabView.headerForeground = [NSColor labelColor];

      OsuiTabStripTarget *target =
          [[OsuiTabStripTarget alloc] initWithHandle:(jlong)(intptr_t)tabView];
      [tabView setDelegate:target];

      if (!g_tabTargets) g_tabTargets = [[NSMutableDictionary alloc] init];
      g_tabTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)tabView]] = target;

      osui_attach_view(parentView, tabView);
    }
  });
  return (jlong)(intptr_t)tabView;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetClosable(JNIEnv *env,
    jobject thiz, jlong handle, jboolean closable) {
  (void)env;
  (void)thiz;
  osui_on_main(^{
    OsuiTabView *tabView = (OsuiTabView *)(intptr_t)handle;
    if (!tabView) return;
    tabView.showsCloseButtons = (BOOL)closable;
    [tabView setTabViewType:closable ? NSNoTabsNoBorder : NSTopTabsBezelBorder];
    [tabView setNeedsDisplay:YES];
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetVerticalAlignment(JNIEnv *env,
    jobject thiz, jlong handle, jint alignment) {
  (void)env;
  (void)thiz;
  if (alignment < OsuiVerticalAlignmentTop || alignment > OsuiVerticalAlignmentBottom) {
    alignment = OsuiVerticalAlignmentCenter;
  }
  osui_on_main(^{
    OsuiTabView *tabView = (OsuiTabView *)(intptr_t)handle;
    if (!tabView) return;
    tabView.labelVerticalAlignment = alignment;
    [tabView setNeedsDisplay:YES];
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nTabStripGetVerticalAlignment(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block jint alignment = OsuiVerticalAlignmentCenter;
  osui_on_main(^{
    OsuiTabView *tabView = (OsuiTabView *)(intptr_t)handle;
    if (tabView) alignment = tabView.labelVerticalAlignment;
  });
  return alignment;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetPalette(JNIEnv *env, jobject thiz,
    jlong handle, jdoubleArray background, jdoubleArray foreground) {
  (void)thiz;
  if (!background || !foreground ||
      (*env)->GetArrayLength(env, background) < 4 ||
      (*env)->GetArrayLength(env, foreground) < 4) return;

  jdouble bg[4], fg[4];
  (*env)->GetDoubleArrayRegion(env, background, 0, 4, bg);
  (*env)->GetDoubleArrayRegion(env, foreground, 0, 4, fg);
  jdouble bgR = bg[0], bgG = bg[1], bgB = bg[2], bgA = bg[3];
  jdouble fgR = fg[0], fgG = fg[1], fgB = fg[2], fgA = fg[3];

  osui_on_main(^{
    OsuiTabView *tabView = (OsuiTabView *)(intptr_t)handle;
    if (!tabView) return;
    tabView.headerBackground =
        [NSColor colorWithSRGBRed:bgR green:bgG blue:bgB alpha:bgA];
    tabView.headerForeground =
        [NSColor colorWithSRGBRed:fgR green:fgG blue:fgB alpha:fgA];
    [tabView setNeedsDisplay:YES];
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripGetPalette(JNIEnv *env, jobject thiz,
    jlong handle, jdoubleArray out) {
  (void)thiz;
  if (!out || (*env)->GetArrayLength(env, out) < 8) return;

  __block NSColor *background = nil;
  __block NSColor *foreground = nil;
  osui_on_main(^{
    OsuiTabView *tabView = (OsuiTabView *)(intptr_t)handle;
    if (!tabView) return;
    background = [tabView.headerBackground retain];
    foreground = [tabView.headerForeground retain];
  });

  CGFloat br = 0, bg = 0, bb = 0, ba = 0;
  CGFloat fr = 0, fg = 0, fb = 0, fa = 0;
  if (background) [background getRed:&br green:&bg blue:&bb alpha:&ba];
  if (foreground) [foreground getRed:&fr green:&fg blue:&fb alpha:&fa];
  jdouble values[8] = {br, bg, bb, ba, fr, fg, fb, fa};
  (*env)->SetDoubleArrayRegion(env, out, 0, 8, values);
  [background release];
  [foreground release];
}

// Replaces the whole tab list. Every existing tab is removed, a fresh tab is
// added per label, and — because a tab strip always shows exactly one tab — the
// first tab is selected (silently) when there is at least one; an empty list
// leaves nothing selected. The Java String[] is converted to an immutable
// NSArray on this thread (the JNI env belongs to it), then handed to the tab
// strip on the main thread.
//
// The whole rebuild runs with the delegate suppressed, not just the explicit
// selection: adding the first tab to an empty tab view auto-selects it, and
// that auto-selection drives the delegate too. An unsuppressed re-entry would
// re-enter Java on the main thread while the calling thread still waits inside
// the dispatch — and a caller such as the tabs manager holds its monitor across
// the call, so the re-entered selection would deadlock on it (probe-verified).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetTabs(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray tabs) {
  (void)thiz;
  osui_store_vm(env);
  NSTabView *tabView = (NSTabView *)(intptr_t)handle;
  if (!tabView) return;

  NSMutableArray *tmp = [NSMutableArray array];
  jsize count = tabs ? (*env)->GetArrayLength(env, tabs) : 0;
  for (jsize i = 0; i < count; i++) {
    jstring element = (jstring)(*env)->GetObjectArrayElement(env, tabs, i);
    [tmp addObject:osui_nsstring(env, element, "")];
    if (element) (*env)->DeleteLocalRef(env, element);
  }
  NSArray *nsTabs = [[NSArray alloc] initWithArray:tmp];   // retained; we own it

  osui_on_main(^{
    @autoreleasepool {
      OsuiTabStripTarget *target = osui_tab_target(handle);
      if (!target) return;

      // The whole rebuild is a programmatic write: keep the delegate silent
      // for it, auto-selection included.
      target.suppressEvent = YES;

      // Drop every existing tab, then add one per label. Removing the selected
      // tab leaves nothing selected, so the selection is rebuilt below.
      while ([tabView numberOfTabViewItems] > 0) {
        [tabView removeTabViewItem:[tabView tabViewItemAtIndex:0]];
      }
      for (NSString *label in nsTabs) {
        NSTabViewItem *item =
            [[NSTabViewItem alloc] initWithIdentifier:label];
        [item setLabel:label];
        [tabView addTabViewItem:item];
      }

      // A tab strip always shows exactly one tab: select the first when there
      // is one.
      if ([tabView numberOfTabViewItems] > 0) {
        [tabView selectTabViewItemAtIndex:0];
      }
      [tabView setNeedsDisplay:YES];
      target.suppressEvent = NO;
    }
  });

  [nsTabs release];   // balance the alloc above
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetDragPayloads(JNIEnv *env,
    jobject thiz, jlong handle, jobjectArray payloads) {
  (void)thiz;
  osui_store_vm(env);
  NSMutableArray *tmp = [NSMutableArray array];
  jsize count = payloads ? (*env)->GetArrayLength(env, payloads) : 0;
  for (jsize i = 0; i < count; i++) {
    jstring element = (jstring)(*env)->GetObjectArrayElement(env, payloads, i);
    [tmp addObject:osui_nsstring(env, element, "")];
    if (element) (*env)->DeleteLocalRef(env, element);
  }
  NSArray *nsPayloads = [[NSArray alloc] initWithArray:tmp];
  osui_on_main(^{
    OsuiTabView *tabView = (OsuiTabView *)(intptr_t)handle;
    if (tabView) tabView.dragPayloads = nsPayloads;
  });
  [nsPayloads release];
}

// Returns the current tab list as a java.lang.String[]. The values are read on
// the main thread (AppKit is not thread-safe) one at a time and converted here.
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nTabStripGetTabs(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  __block jsize count = 0;
  osui_on_main(^{
    NSTabView *tabView = (NSTabView *)(intptr_t)handle;
    if (tabView) count = (jsize)[tabView numberOfTabViewItems];
  });

  jclass stringClass = (*env)->FindClass(env, "java/lang/String");
  jobjectArray result = (*env)->NewObjectArray(env, count, stringClass, NULL);
  for (jsize i = 0; i < count; i++) {
    __block NSString *element = nil;
    osui_on_main(^{
      NSTabView *tabView = (NSTabView *)(intptr_t)handle;
      if (tabView && i < (jsize)[tabView numberOfTabViewItems]) {
        element = [[tabView tabViewItemAtIndex:i] label];
      }
    });
    const char *utf8 = element ? [element UTF8String] : "";
    jstring jstr = (*env)->NewStringUTF(env, utf8);
    if (result) {
      (*env)->SetObjectArrayElement(env, result, i, jstr);
    }
    if (jstr) (*env)->DeleteLocalRef(env, jstr);
  }
  return result;
}

// Selects a tab without firing an event: the delegate consults the
// `suppressEvent` flag, so a programmatic write stays silent. An out-of-range
// index is ignored (selectTabViewItemAtIndex: would raise), matching the list
// box; a tab strip always shows one tab, so it cannot be deselected either.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSTabView *tabView = (NSTabView *)(intptr_t)handle;
  if (!tabView) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTabStripTarget *target = osui_tab_target(handle);
      if (!target) return;
      NSInteger count = [tabView numberOfTabViewItems];
      if (index < 0 || index >= count) return;   // out of range: ignore
      target.suppressEvent = YES;
      [tabView selectTabViewItemAtIndex:index];
      [tabView setNeedsDisplay:YES];
      target.suppressEvent = NO;
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTabStripClose(JNIEnv *env,
    jobject thiz, jlong handle, jint index) {
  (void)env;
  (void)thiz;
  OsuiTabView *tabView = (OsuiTabView *)(intptr_t)handle;
  if (!tabView) return;

  osui_on_main(^{
    if (!tabView.showsCloseButtons) return;
    if (index < 0 || index >= tabView.numberOfTabViewItems) return;
    [tabView selectTabViewItemAtIndex:index];
    osui_fire_click(handle);
  });
}

// The selected tab item is authoritative; -1 when there are no tabs (or none
// selected). The index is read off the selected item on the main thread.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nTabStripGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block jint index = -1;
  osui_on_main(^{
    NSTabView *tabView = (NSTabView *)(intptr_t)handle;
    if (tabView) {
      NSTabViewItem *selected = [tabView selectedTabViewItem];
      if (selected) {
        NSInteger idx = [tabView indexOfTabViewItem:selected];
        if (idx != NSNotFound) index = (jint)idx;
      }
    }
  });
  return index;
}

// The tab view is an NSView, not an NSControl, so it has no native enabled
// state; `enabled` is the user intent remembered on the target.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiTabStripTarget *target = osui_tab_target(handle);
    if (target) target.userEnabled = (enabled ? YES : NO);
    OsuiTabView *tabView = (OsuiTabView *)(intptr_t)handle;
    if (tabView) {
      tabView.userEnabled = (enabled ? YES : NO);
      [tabView setNeedsDisplay:YES];
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTabStripIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiTabStripTarget *target = osui_tab_target(handle);
    e = target ? target.userEnabled : YES;
  });
  return (jboolean)e;
}

// Visibility and geometry apply to the tab view itself (it is attached directly).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  osui_on_main(^{
    NSTabView *tabView = (NSTabView *)(intptr_t)handle;
    if (tabView) {
      [tabView setHidden:!(BOOL)visible];
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTabStripIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL hidden = YES;
  osui_on_main(^{
    NSTabView *tabView = (NSTabView *)(intptr_t)handle;
    hidden = tabView ? [tabView isHidden] : YES;
  });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)env;
  (void)thiz;
  osui_on_main(^{
    NSTabView *tabView = (NSTabView *)(intptr_t)handle;
    if (tabView) {
      [tabView setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
    }
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  osui_on_main(^{
    NSTabView *tabView = (NSTabView *)(intptr_t)handle;
    if (tabView) frame = [tabView frame];
  });

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Tab strip: Scala selection callback registration
// ---------------------------------------------------------------------------
// Shares the combo box / list box registration table and SelectionCallback
// contract: a tab strip reports the same SelectionChangeEvent, so it routes
// through the same dispatch. At most one registration per native handle; a
// NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_selectionCount; i++) {
    if (g_selections[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_selections[slot].callback) (*env)->DeleteGlobalRef(env, g_selections[slot].callback);
      if (g_selections[slot].cls)      (*env)->DeleteGlobalRef(env, g_selections[slot].cls);
      if (slot != g_selectionCount - 1) g_selections[slot] = g_selections[g_selectionCount - 1];
      memset(&g_selections[g_selectionCount - 1], 0, sizeof(OsuiSelectionReg));
      g_selectionCount--;
    }
  } else {
    if (slot < 0) {
      if (g_selectionCount == g_selectionCap) {
        int newCap = g_selectionCap ? g_selectionCap * 2 : 16;
        OsuiSelectionReg *grown = (OsuiSelectionReg *)realloc(g_selections,
            (size_t)newCap * sizeof(OsuiSelectionReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_selections   = grown;
        g_selectionCap = newCap;
      }
      slot = g_selectionCount++;
      memset(&g_selections[slot], 0, sizeof(OsuiSelectionReg));
    }
    if (g_selections[slot].callback) (*env)->DeleteGlobalRef(env, g_selections[slot].callback);
    if (g_selections[slot].cls)      (*env)->DeleteGlobalRef(env, g_selections[slot].cls);
    g_selections[slot].handle   = handle;
    g_selections[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_selections[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: select a tab as if the user picked it from the strip.
//
// This drives AppKit's real selection path (`selectTabViewItemAtIndex:`), which
// fires the delegate, which fires the Scala callback — so the registration and
// dispatch logic is genuinely exercised rather than bypassed. The delegate's
// `suppressEvent` flag is cleared so the event is reported, exactly as a user
// pick would be. The whole path is synchronous (the delegate runs within the
// selection call), so the caller observes the event before this returns. An
// out-of-range index is ignored (the call would raise).
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTabStripSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index) {
  (void)thiz;
  osui_store_vm(env);
  NSTabView *tabView = (NSTabView *)(intptr_t)handle;
  if (!tabView) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiTabStripTarget *target = osui_tab_target(handle);
      if (target) {
        target.suppressEvent = NO;
      }
      NSInteger count = [tabView numberOfTabViewItems];
      if (index >= 0 && index < count) {
        [tabView selectTabViewItemAtIndex:index];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTabStripHitTestIsSelf(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y) {
  (void)env;
  (void)thiz;
  NSTabView *tabView = (NSTabView *)(intptr_t)handle;
  if (!tabView) return JNI_FALSE;

  __block BOOL isSelf = NO;
  osui_on_main(^{
    NSView *root = [[tabView window] contentView];
    if (!root) return;
    NSPoint localPoint = NSMakePoint((CGFloat)x, (CGFloat)y);
    NSPoint rootPoint = [tabView convertPoint:localPoint toView:root];
    isSelf = [root hitTest:rootPoint] == tabView;
  });
  return (jboolean)isSelf;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTabStripMouseDown(JNIEnv *env,
    jobject thiz, jlong handle, jint index, jint y) {
  (void)env;
  (void)thiz;
  OsuiTabView *tabView = (OsuiTabView *)(intptr_t)handle;
  if (!tabView) return;

  osui_on_main(^{
    if (tabView.showsCloseButtons) {
      if (index < 0 || index >= tabView.numberOfTabViewItems) return;
      [tabView selectTabViewItemAtIndex:index];
      return;
    }
    NSRect bounds = tabView.bounds;
    if (index < 0 || index >= tabView.numberOfTabViewItems) return;

    CGFloat x = NSNotFound;
    for (CGFloat candidateX = NSMinX(bounds);
         candidateX < NSMaxX(bounds) && x == NSNotFound;
         candidateX += 1.0) {
      for (CGFloat candidateY = NSMinY(bounds);
           candidateY < NSMaxY(bounds);
           candidateY += 1.0) {
        NSTabViewItem *item =
            [tabView tabViewItemAtPoint:NSMakePoint(candidateX, candidateY)];
        if (item && [tabView indexOfTabViewItem:item] == index) {
          x = candidateX;
          break;
        }
      }
    }
    if (x == NSNotFound) return;

    NSWindow *window = [tabView window];
    NSPoint location = [tabView convertPoint:NSMakePoint(x, y) toView:nil];
    NSEvent *event = [NSEvent mouseEventWithType:NSEventTypeLeftMouseDown
                                        location:location
                                   modifierFlags:0
                                       timestamp:[NSDate timeIntervalSinceReferenceDate]
                                    windowNumber:window ? [window windowNumber] : 0
                                         context:nil
                                     eventNumber:0
                                      clickCount:1
                                        pressure:1.0];
    if (window) [window sendEvent:event];
    else [tabView mouseDown:event];
  });
}
