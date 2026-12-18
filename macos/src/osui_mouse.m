// Mouse events — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Mouse component (an NSControl that reports pointer gestures and drops)
//
// AppKit routes mouse events to the view under the cursor — no focus needed,
// unlike the keyboard. A mouse component is an NSControl subclass that
// overrides mouseDown:/mouseUp:/mouseMoved:/mouseDragged: to report every
// gesture. The base is NSControl (not a bare NSView) so the enabled switch is
// the control's own, like every other widget here. A mouse has no text of its
// own — it is an input surface, not a display — so there is no title machinery
// and `text` is always empty in Scala.
//
// Probe-verified behaviour shapes the simulate path: the four mouse handlers
// are plain NSResponder methods — invoking one directly with a synthesised
// NSEvent fires the handler synchronously, with no run loop and no key window
// (AppKit's real event routing to the view under the cursor does not settle
// headlessly). The simulate helpers therefore synthesise an NSEvent and invoke
// the handler directly, exercising the real handler rather than bypassing it.
//
// The coordinates are converted from the window's coordinate system onto the
// view itself, so a listener gets the point local to the widget; the helpers
// convert the caller's local point back onto the window for the synthesised
// event, so the round-trip lands exactly on the point passed (probe-verified,
// fractional coordinates included). The button is derived from the event's
// TYPE, not its buttonNumber: a synthesised right-mouse-down reports
// buttonNumber 0 (the factory has no button parameter), so the type is the
// only reliable source — the two maps below are exact inverses.
//
// The modifiers ride as the osui.common.KeyModifiers bitmask: this module maps
// the toolkit's NSEventModifierFlags onto those bits on the way out (and back
// onto NSEventModifierFlags when synthesising), kept in lockstep with
// osui_keyboard.m and the Scala constants.
//
// Drag-and-drop is the pointer input's other half: the component registers for
// the string drag type at creation, accepts any drop of a registered type in
// draggingEntered:, and reports the dropped payload's text in
// performDragOperation: — the same handler the simulate helper drives with a
// minimal NSDraggingInfo stand-in (probe-verified: a stand-in answering only
// what the handler reads fires the real path, with conformance warnings but no
// errors).
//
// The component can also initiate a drag: a non-empty drag payload (set with
// nMouseSetDragPayload) makes mouseDragged: begin an NSDraggingSession
// carrying the payload on the surface-drag type instead of reporting the
// gesture. The session is gated on the event's window number, so the
// simulate helpers — which synthesise events with window number 0 — never
// start one and keep reporting the gesture as before.
// ---------------------------------------------------------------------------

// The modifier bits and their NSEventModifierFlags mapping live in the shared
// core (osui_core.m, declared in osui_internal.h) — the keyboard, the text
// area and menu items map the same bits the same way.

// osui.common.MouseButton jniValue -> the NSEventType of a press / release /
// drag of that button, for synthesising.
static NSEventType osui_press_type(jint button) {
  switch (button) {
    case 1:  return NSEventTypeRightMouseDown;
    case 2:  return NSEventTypeOtherMouseDown;
    default: return NSEventTypeLeftMouseDown;
  }
}

static NSEventType osui_release_type(jint button) {
  switch (button) {
    case 1:  return NSEventTypeRightMouseUp;
    case 2:  return NSEventTypeOtherMouseUp;
    default: return NSEventTypeLeftMouseUp;
  }
}

static NSEventType osui_drag_type(jint button) {
  switch (button) {
    case 1:  return NSEventTypeRightMouseDragged;
    case 2:  return NSEventTypeOtherMouseDragged;
    default: return NSEventTypeLeftMouseDragged;
  }
}

// The button a press / release / drag event carries, derived from its type —
// the exact inverse of the three maps above. A move carries no button of its
// own; it is reported as the primary (Left), so one event shape serves every
// gesture.
static jint osui_event_button(NSEventType type) {
  switch (type) {
    case NSEventTypeRightMouseDown:
    case NSEventTypeRightMouseUp:
    case NSEventTypeRightMouseDragged:
      return 1;
    case NSEventTypeOtherMouseDown:
    case NSEventTypeOtherMouseUp:
    case NSEventTypeOtherMouseDragged:
      return 2;
    default:
      return 0;
  }
}

// A minimal NSDraggingInfo stand-in: a drop only needs the members the handler
// reads — the pasteboard carrying the payload. AppKit's real drag objects
// answer the rest of the protocol; this one answers what
// performDragOperation: asks of it. The pasteboard declares `type` (the string
// type for a mouse drop, the surface-drag type for a window drop) and carries
// the payload as its string. Created with alloc/init and released by the
// caller (this module is compiled without ARC). The @interface is declared in
// osui_internal.h so the window translation unit can drive it too.
@implementation OsuiSimulatedDrag {
  NSString *_data;
  NSString *_type;
  NSPoint _location;
}

- (instancetype)initWithData:(NSString *)data type:(NSString *)type {
  return [self initWithData:data type:type location:NSZeroPoint];
}

- (instancetype)initWithData:(NSString *)data type:(NSString *)type location:(NSPoint)location {
  self = [super init];
  if (self) {
    _data = [data copy];
    _type = [type copy];
    _location = location;
  }
  return self;
}

- (void)dealloc {
  [_data release];
  [_type release];
  [super dealloc];
}

// The one member the drop handler reads: a pasteboard carrying the payload as
// its string, on the type the handler reads.
- (NSPasteboard *)draggingPasteboard {
  NSPasteboard *pb = [NSPasteboard pasteboardWithName:NSPasteboardNameDrag];
  NSString *type = _type ?: NSPasteboardTypeString;
  [pb declareTypes:@[type] owner:nil];
  [pb setString:(_data ?: @"") forType:type];
  return pb;
}

- (NSPoint)draggingLocation {
  return _location;
}

@end

// The pasteboard writer a surface drag session carries its payload in: it
// answers the two writable-types members with the surface-drag type and returns
// the payload's text for it. The dragging item retains the writer and the
// session retains the item (probe-verified), so the drag view releases its
// creation refs once the session has begun. Created with alloc/init and
// released by the caller (this module is compiled without ARC).
@interface OsuiDragWriter : NSObject <NSPasteboardWriting>
- (instancetype)initWithPayload:(NSString *)payload;
@end

@implementation OsuiDragWriter {
  NSString *_payload;
}

- (instancetype)initWithPayload:(NSString *)payload {
  self = [super init];
  if (self) {
    _payload = [payload copy];
  }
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
  return @[osui_surface_drag_type()];
}

- (id)pasteboardPropertyListForType:(NSPasteboardType)type {
  if ([type isEqualToString:osui_surface_drag_type()]) return _payload;
  return nil;
}

@end

@interface OsuiMouseView : NSControl <NSDraggingSource>
/// The payload a drag started on this view carries; empty means drags are not
/// sessions (the view only reports the gesture).
@property (nonatomic, copy) NSString *dragPayload;
@end

@implementation OsuiMouseView

// Report a gesture: convert the event's window-relative location onto this
// view (probe-verified headlessly), derive the button from the event's type,
// and fire the matching gesture method. The handle IS the view pointer (like
// every other widget's native handle), so this is a cast, not a lookup.
- (void)reportGesture:(NSEvent *)event kind:(jint)kind {
  jlong handle = (jlong)(intptr_t)self;
  NSPoint local = [self convertPoint:[event locationInWindow] fromView:nil];
  osui_fire_mouse(handle, (jdouble)local.x, (jdouble)local.y,
      osui_event_button([event type]), (jint)[event clickCount],
      osui_key_modifiers([event modifierFlags]), kind);
}

// The four gesture handlers report the gesture and consume the event: they
// deliberately do NOT chain to super. Chaining was probe-verified to let the
// event reach another view's handler — a press synthesised on one mouse also
// fired the handler of an overlapping sibling mouse in the same window — which
// breaks isolation between mice. The component's contract is to report the
// gesture it is given, so it ends the chain here.

// Report a button press.
- (void)mouseDown:(NSEvent *)event {
  [self reportGesture:event kind:OSUI_MOUSE_PRESS];
}

// Report a button release.
- (void)mouseUp:(NSEvent *)event {
  [self reportGesture:event kind:OSUI_MOUSE_RELEASE];
}

// Report a pointer move.
- (void)mouseMoved:(NSEvent *)event {
  [self reportGesture:event kind:OSUI_MOUSE_MOVE];
}

// Report a pointer drag (the pointer moves with a button held) — or, when the
// view carries a drag payload and the event comes from a real window, start a
// drag session carrying the payload instead. The session is gated on the
// event's window number: a synthesised event (the simulate helpers, which
// build events with window number 0) never starts one, so the test paths keep
// reporting the gesture exactly as before.
- (void)mouseDragged:(NSEvent *)event {
  NSString *payload = self.dragPayload;
  if (payload.length > 0 && [event windowNumber] != 0) {
    [self beginDragSessionWithEvent:event];
    return;
  }
  [self reportGesture:event kind:OSUI_MOUSE_DRAG];
}

// Start the drag session: a dragging item carrying the payload on the
// surface-drag type, begun with this event and this view as the source. The
// session retains the item and the item retains the writer (probe-verified),
// so the creation refs balance here.
- (void)beginDragSessionWithEvent:(NSEvent *)event {
  OsuiDragWriter *writer =
      [[OsuiDragWriter alloc] initWithPayload:self.dragPayload];
  NSDraggingItem *item =
      [[NSDraggingItem alloc] initWithPasteboardWriter:writer];
  [item setDraggingFrame:[self bounds] contents:nil];
  [self beginDraggingSessionWithItems:@[item] event:event source:self];
  [writer release];
  [item release];
}

// The one required NSDraggingSource member: the operations a drop from this
// source may perform.
- (NSDragOperation)draggingSession:(NSDraggingSession *)session
    sourceOperationMaskForDraggingContext:(NSDraggingContext)context {
  return NSDragOperationCopy;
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
    if (!inside) osui_fire_surface_drag_end((jlong)(intptr_t)self, self.dragPayload);
  }
}

// Drag-and-drop: accept any drop whose type this component registered for
// (the string type, registered at creation).
- (NSDragOperation)draggingEntered:(id<NSDraggingInfo>)sender {
  return NSDragOperationCopy;
}

// ... and confirm the drop is allowed to proceed (AppKit asks before it
// performs the drop).
- (BOOL)prepareForDragOperation:(id<NSDraggingInfo>)sender {
  return YES;
}

// Report the drop: read the payload's text off the drag pasteboard and fire
// the drop callback. The real path (a user drop) and the simulate path (a
// stand-in driving this same handler) both land here.
- (BOOL)performDragOperation:(id<NSDraggingInfo>)sender {
  jlong handle = (jlong)(intptr_t)self;
  NSString *data =
      [[sender draggingPasteboard] stringForType:NSPasteboardTypeString];
  osui_fire_drop(handle, data ?: @"");
  return YES;
}

// The drag payload is a copied property; release it when the view goes.
- (void)dealloc {
  [_dragPayload release];
  [super dealloc];
}

@end

// ---------------------------------------------------------------------------
// Mouse JNI functions
// ---------------------------------------------------------------------------

// Creates the mouse component and attaches it to its parent. The component
// starts with no listeners; a mouse callback is registered right after creation
// (which is also how a later replacement arrives). It registers for the string
// drag type at creation, so a real drop of a string reaches the drop handler.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMouseCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiMouseView *view = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      view = [[OsuiMouseView alloc] initWithFrame:frame];
      [view registerForDraggedTypes:@[NSPasteboardTypeString]];

      // The mouse is attached directly: geometry and visibility apply to it
      // itself.
      osui_attach_view(parentView, view);
    }
  });
  return (jlong)(intptr_t)view;
}

// The mouse is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return;
  osui_on_main(^{
    [control setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nMouseIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [control isEnabled]; });
  return (jboolean)e;
}

// Visibility and geometry apply to the mouse itself (it is attached directly).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nMouseIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [view isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseGetBounds(JNIEnv *env, jobject thiz,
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

// ---------------------------------------------------------------------------
// Mouse: Scala callback registration
// ---------------------------------------------------------------------------
// Owns its own registration table and MouseCallback contract: a mouse gesture
// is neither a click nor a value change, so it routes through its own dispatch.
// At most one registration per native handle; a NULL callback removes it. The
// one callback carries every gesture plus the drop — the fire dispatcher picks
// the press / release / move / drag method from the gesture kind, and the drop
// dispatcher calls the drop method.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseSetMouseCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_mouseCount; i++) {
    if (g_mouses[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_mouses[slot].callback) (*env)->DeleteGlobalRef(env, g_mouses[slot].callback);
      if (g_mouses[slot].cls)      (*env)->DeleteGlobalRef(env, g_mouses[slot].cls);
      if (slot != g_mouseCount - 1) g_mouses[slot] = g_mouses[g_mouseCount - 1];
      memset(&g_mouses[g_mouseCount - 1], 0, sizeof(OsuiMouseReg));
      g_mouseCount--;
    }
  } else {
    if (slot < 0) {
      if (g_mouseCount == g_mouseCap) {
        int newCap = g_mouseCap ? g_mouseCap * 2 : 16;
        OsuiMouseReg *grown = (OsuiMouseReg *)realloc(g_mouses,
            (size_t)newCap * sizeof(OsuiMouseReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_mouses   = grown;
        g_mouseCap = newCap;
      }
      slot = g_mouseCount++;
      memset(&g_mouses[slot], 0, sizeof(OsuiMouseReg));
    }
    if (g_mouses[slot].callback) (*env)->DeleteGlobalRef(env, g_mouses[slot].callback);
    if (g_mouses[slot].cls)      (*env)->DeleteGlobalRef(env, g_mouses[slot].cls);
    g_mouses[slot].handle   = handle;
    g_mouses[slot].callback = (*env)->NewGlobalRef(env, callback);
    // Remember the runtime class so method lookup is never ambiguous.
    g_mouses[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helpers: act on the mouse as if the user did.
// ---------------------------------------------------------------------------
// Each synthesises a real NSEvent and invokes the view's handler directly
// (probe-verified: the handler fires synchronously with no run loop and no key
// window), so the real handler — coordinate conversion, button derivation and
// dispatch included — is exercised rather than bypassed. The point arrives in
// the component's own coordinate space (what the event reports) and is
// converted onto the window for the synthesised event, so the handler's
// window->local conversion lands exactly on the point passed (probe-verified,
// fractional coordinates included). The button arrives as an
// osui.common.MouseButton jniValue and selects the event type; the modifiers
// arrive as osui.common.KeyModifiers bits and are mapped back onto
// NSEventModifierFlags for the synthesised event.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMousePress(JNIEnv *env, jobject thiz,
    jlong handle, jdouble x, jdouble y, jint button, jint clickCount,
    jint modifiers) {
  (void)thiz;
  OsuiMouseView *view = (OsuiMouseView *)(intptr_t)handle;
  if (!view) return;
  NSEventModifierFlags cocoaMods = osui_cocoa_modifiers(modifiers);
  NSEventType type = osui_press_type(button);
  osui_on_main(^{
    @autoreleasepool {
      NSPoint windowLoc = [view convertPoint:NSMakePoint((CGFloat)x, (CGFloat)y)
                                    toView:nil];
      NSEvent *event = [NSEvent mouseEventWithType:type
                                          location:windowLoc
                                     modifierFlags:cocoaMods
                                         timestamp:[NSDate timeIntervalSinceReferenceDate]
                                      windowNumber:0
                                            context:nil
                                       eventNumber:0
                                        clickCount:(NSUInteger)clickCount
                                          pressure:0.0f];
      [view mouseDown:event];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMouseRelease(JNIEnv *env, jobject thiz,
    jlong handle, jdouble x, jdouble y, jint button, jint clickCount,
    jint modifiers) {
  (void)thiz;
  OsuiMouseView *view = (OsuiMouseView *)(intptr_t)handle;
  if (!view) return;
  NSEventModifierFlags cocoaMods = osui_cocoa_modifiers(modifiers);
  NSEventType type = osui_release_type(button);
  osui_on_main(^{
    @autoreleasepool {
      NSPoint windowLoc = [view convertPoint:NSMakePoint((CGFloat)x, (CGFloat)y)
                                    toView:nil];
      NSEvent *event = [NSEvent mouseEventWithType:type
                                          location:windowLoc
                                     modifierFlags:cocoaMods
                                         timestamp:[NSDate timeIntervalSinceReferenceDate]
                                      windowNumber:0
                                            context:nil
                                       eventNumber:0
                                        clickCount:(NSUInteger)clickCount
                                          pressure:0.0f];
      [view mouseUp:event];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMouseMove(JNIEnv *env, jobject thiz,
    jlong handle, jdouble x, jdouble y, jint modifiers) {
  (void)thiz;
  OsuiMouseView *view = (OsuiMouseView *)(intptr_t)handle;
  if (!view) return;
  NSEventModifierFlags cocoaMods = osui_cocoa_modifiers(modifiers);
  osui_on_main(^{
    @autoreleasepool {
      NSPoint windowLoc = [view convertPoint:NSMakePoint((CGFloat)x, (CGFloat)y)
                                    toView:nil];
      NSEvent *event = [NSEvent mouseEventWithType:NSEventTypeMouseMoved
                                          location:windowLoc
                                     modifierFlags:cocoaMods
                                         timestamp:[NSDate timeIntervalSinceReferenceDate]
                                      windowNumber:0
                                            context:nil
                                       eventNumber:0
                                        clickCount:0
                                          pressure:0.0f];
      [view mouseMoved:event];
    }
  });
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMouseDrag(JNIEnv *env, jobject thiz,
    jlong handle, jdouble x, jdouble y, jint button, jint modifiers) {
  (void)thiz;
  OsuiMouseView *view = (OsuiMouseView *)(intptr_t)handle;
  if (!view) return;
  NSEventModifierFlags cocoaMods = osui_cocoa_modifiers(modifiers);
  NSEventType type = osui_drag_type(button);
  osui_on_main(^{
    @autoreleasepool {
      NSPoint windowLoc = [view convertPoint:NSMakePoint((CGFloat)x, (CGFloat)y)
                                    toView:nil];
      NSEvent *event = [NSEvent mouseEventWithType:type
                                          location:windowLoc
                                     modifierFlags:cocoaMods
                                         timestamp:[NSDate timeIntervalSinceReferenceDate]
                                      windowNumber:0
                                            context:nil
                                       eventNumber:0
                                        clickCount:0
                                          pressure:0.0f];
      [view mouseDragged:event];
    }
  });
}

// Drops `data` onto the mouse as if the user dropped it: a minimal
// NSDraggingInfo stand-in carrying the payload on its pasteboard drives the
// view's real performDragOperation: (probe-verified: the handler fires
// synchronously with no run loop), so the real handler — payload read and
// dispatch included — is exercised rather than bypassed.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateDrop(JNIEnv *env, jobject thiz,
    jlong handle, jstring data) {
  (void)thiz;
  OsuiMouseView *view = (OsuiMouseView *)(intptr_t)handle;
  if (!view) return;
  NSString *nsData = osui_nsstring(env, data, "");
  osui_on_main(^{
    @autoreleasepool {
      OsuiSimulatedDrag *info =
          [[OsuiSimulatedDrag alloc] initWithData:nsData type:NSPasteboardTypeString];
      // The stand-in answers only the members the handler reads, so it is
      // passed as a plain id (the cast is compile-time only; the real drag
      // objects AppKit passes answer the whole protocol).
      [view performDragOperation:(id)info];
      [info release];   // balance the alloc above
    }
  });
}

// ---------------------------------------------------------------------------
// Mouse: the drag payload
// ---------------------------------------------------------------------------
// The payload a drag started on the view carries — what a surface drag session
// writes onto the drag pasteboard. Empty (the default) means drags are not
// sessions: mouseDragged: only reports the gesture. Setting it makes the view
// begin a drag session when a real drag event arrives (gated on the event's
// window number, so the simulate helpers never start one).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseSetDragPayload(JNIEnv *env, jobject thiz,
    jlong handle, jstring payload) {
  (void)thiz;
  OsuiMouseView *view = (OsuiMouseView *)(intptr_t)handle;
  if (!view) return;
  NSString *nsPayload = osui_nsstring(env, payload, "");
  osui_on_main(^{
    view.dragPayload = nsPayload;
  });
}

// The payload a drag started on the view carries; empty when it carries none.
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nMouseGetDragPayload(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)thiz;
  OsuiMouseView *view = (OsuiMouseView *)(intptr_t)handle;
  __block NSString *payload = @"";
  if (view) {
    osui_on_main(^{ payload = view.dragPayload ?: @""; });
  }
  if (!payload) payload = @"";
  return (*env)->NewStringUTF(env, [payload UTF8String]);
}
