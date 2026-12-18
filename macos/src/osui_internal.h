#ifndef OSUI_INTERNAL_H
#define OSUI_INTERNAL_H

/*
 * Shared layer of the os-ui macOS native module.
 *
 * This header declares the state and helpers every widget file needs;
 * osui_core.m defines them. Each widget lives in its own translation unit
 * (osui_<widget>.m) and includes this header plus osui_jni.h.
 *
 * Threading model
 * ---------------
 * AppKit is not thread-safe: UI objects must be created and used from the
 * main thread, and its event loop may only be entered on the process main
 * thread (`pthread_main_np()`).
 *
 * On modern JDKs the Java `main` method executes on a *spawned* thread rather
 * than the process main thread. Two consequences:
 *   1. Every widget call is marshalled onto GCD's main dispatch queue.
 *   2. The event pump is posted to the main queue as well, and the calling
 *      thread parks until the pump stops. Entering `[NSApp run]` directly from
 *      the JVM thread traps with EXC_BREAKPOINT in `NSUpdateCycleInitialize`.
 *
 * Native handles are Objective-C object pointers stored as `jlong`.
 *
 * Events
 * ------
 * Each widget's AppKit target/action or notification observer routes through
 * the `osui_fire_*` dispatcher below, which looks up the Scala callback
 * registered for that handle and invokes it with the event payload. The
 * methodID is always taken from the callback's INTERFACE, never a runtime
 * class, so one cached methodID serves every widget that reports that event.
 */

#import <Cocoa/Cocoa.h>
#import <jni.h>
#import <objc/runtime.h>
#import <pthread.h>
#import <dispatch/dispatch.h>
#import <stdlib.h>
#import <string.h>
#import <unistd.h>

// ---------------------------------------------------------------------------
// Global state
// ---------------------------------------------------------------------------
extern JavaVM *g_vm;
extern pthread_mutex_t g_lock;

typedef struct {
  jlong  handle;      // native widget handle
  jclass cls;         // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiCallbackReg;

extern OsuiCallbackReg *g_cbs;   // action callbacks, per button
extern int g_cbCount;
extern int g_cbCap;

typedef struct {
  jlong   handle;     // native window handle
  jobject callback;   // JNI global ref
} OsuiCloseReg;

typedef struct {
  jlong   handle;     // native window handle
  jobject callback;   // JNI global ref
} OsuiWindowDropReg;

typedef struct {
  jlong   handle;     // native mouse/tab drag source handle
  jobject callback;   // JNI global ref
} OsuiSurfaceDragEndReg;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiTextReg;

extern OsuiTextReg *g_texts;   // text-change callbacks, per text field
extern int g_textCount;
extern int g_textCap;

// Text field handle -> its observer, so programmatic edits can update the
// remembered value and so the observer can be found when a field is removed.
extern NSMutableDictionary *g_textTargets;

// Text area handle -> its observer (which also owns the enclosing scroll
// view), so programmatic edits can update the remembered value and so
// geometry/visibility can be applied to the whole widget.
extern NSMutableDictionary *g_areaTargets;

// List box handle -> its data source/delegate (which also owns the item list
// and the enclosing scroll view), so selection events can be reported and
// geometry/visibility applied to the whole widget.
extern NSMutableDictionary *g_listTargets;

// Table handle -> its data source/delegate (which also owns the column
// titles, the row grid and the enclosing scroll view), so selection events
// can be reported and geometry/visibility applied to the whole widget.
extern NSMutableDictionary *g_tableTargets;

// Tree handle -> its data source/delegate (which also owns the node labels,
// the parent indices, the stable item objects and the enclosing scroll view),
// so selection events can be reported and geometry/visibility applied to the
// whole widget.
extern NSMutableDictionary *g_treeTargets;

// Browser handle -> its delegate/target (which also owns the node labels, the
// parent indices, the stable item objects, the dedupe memory and the enclosing
// scroll view), so selection events can be reported and geometry/visibility
// applied to the whole widget.
extern NSMutableDictionary *g_browserTargets;

// Slider handle -> its action target (which remembers the last value so the
// next user move can report the value it replaced), so programmatic writes can
// keep that memory in step.
extern NSMutableDictionary *g_sliderTargets;

// Progress bar handle -> its target (which remembers the user's enabled
// intent: the control has no native disabled state of its own).
extern NSMutableDictionary *g_progressTargets;

// Spin box handle -> its action target (which remembers the last value so the
// next user step can report the value it replaced), so programmatic writes can
// keep that memory in step.
extern NSMutableDictionary *g_spinTargets;

// Date picker handle -> its action target (which remembers the last instant so
// the next user pick can report the instant it replaced), so programmatic
// writes can keep that memory in step.
extern NSMutableDictionary *g_dateTargets;

// Colour well handle -> its action target (which remembers the last colour so
// the next user change can report the colour it replaced), so programmatic
// writes can keep that memory in step.
extern NSMutableDictionary *g_colorTargets;

// Font chooser handle -> its target (which owns the font and remembers it so
// the next user change can report the font it replaced), so programmatic writes
// can keep that memory in step.
extern NSMutableDictionary *g_fontTargets;

// File chooser handle -> its target (which owns the picked path), so a pick can
// be reported and the path read back.
extern NSMutableDictionary *g_fileTargets;

// Rating control handle -> its target (which owns the stars and the remembered
// rating), so a rating can be reported, a programmatic write can keep the
// remembered rating in step, and the stars can be redrawn.
extern NSMutableDictionary *g_ratingTargets;

// Calendar view handle -> its target (which owns the day grid and the
// remembered selection), so a pick can be reported, a programmatic write can
// keep the remembered selection in step, and the grid can be redrawn.
extern NSMutableDictionary *g_calendarTargets;

// Panel / group box handle -> its target (which remembers the user's enabled
// intent: the NSBox is an NSView, not an NSControl, so it has no native
// disabled state of its own).
extern NSMutableDictionary *g_boxTargets;

// Stack handle -> its target (which remembers the user's enabled intent and
// the selected card index: the NSStackView is an NSView, not an NSControl, so
// it has no native disabled state, and AppKit exposes no selection accessor).
extern NSMutableDictionary *g_stackTargets;

// Tab strip handle -> its delegate target (which remembers the user's enabled
// intent — the NSTabView is an NSView, not an NSControl, so it has no native
// disabled state — and suppresses events while the bridge makes a programmatic
// selection, so only a user-driven tab pick is reported).
extern NSMutableDictionary *g_tabTargets;

// Split pane handle -> its target (which remembers the user's enabled intent:
// the NSSplitView is an NSView, not an NSControl, so it has no native disabled
// state of its own).
extern NSMutableDictionary *g_splitTargets;

// Toolbar handle -> its delegate target (which owns the item list: NSToolbar
// reads its items through the delegate, and the toolbar's own `delegate`
// property is weak, so the target must keep itself alive by its own retain).
extern NSMutableDictionary *g_toolbarTargets;

// Dialog handle -> its target (which owns the dialog's window and remembers
// whether a modal session is live), so a dismissal can be reported and the
// window shown / hidden.
extern NSMutableDictionary *g_dialogTargets;

// Alert handle -> its target (which owns the NSAlert and its buttons), so a
// button click can be reported and the alert run modally.
extern NSMutableDictionary *g_alertTargets;

// Context menu handle -> the view it is attached to, so popUp can position the
// menu relative to the widget it belongs to (a menu that is not attached pops
// up in screen coordinates instead). Only touched on the main queue.
extern NSMutableDictionary *g_contextMenuViews;

extern OsuiCloseReg *g_closes;   // close callbacks, per window
extern int g_closeCount;
extern int g_closeCap;

extern OsuiWindowDropReg *g_windowDrops;   // panel-drop callbacks, per window
extern int g_windowDropCount;
extern int g_windowDropCap;

extern OsuiSurfaceDragEndReg *g_surfaceDragEnds;
extern int g_surfaceDragEndCount;
extern int g_surfaceDragEndCap;

void osui_fire_surface_drag_end(jlong handle, NSString *payload);

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiToggleReg;

extern OsuiToggleReg *g_toggles;   // toggle callbacks, per check box
extern int g_toggleCount;
extern int g_toggleCap;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiSelectionReg;

extern OsuiSelectionReg *g_selections;   // selection callbacks, per combo box
extern int g_selectionCount;
extern int g_selectionCap;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiActivationReg;

extern OsuiActivationReg *g_activations;   // activation callbacks, per tree
extern int g_activationCount;
extern int g_activationCap;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiValueReg;

extern OsuiValueReg *g_values;   // value-change callbacks, per slider
extern int g_valueCount;
extern int g_valueCap;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiDateReg;

extern OsuiDateReg *g_dates;   // date-change callbacks, per date picker
extern int g_dateCount;
extern int g_dateCap;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiColorReg;

extern OsuiColorReg *g_colors;   // colour-change callbacks, per colour well
extern int g_colorCount;
extern int g_colorCap;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiFontReg;

extern OsuiFontReg *g_fonts;   // font-change callbacks, per font chooser
extern int g_fontCount;
extern int g_fontCap;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiFileReg;

extern OsuiFileReg *g_files;   // file-chosen callbacks, per file chooser
extern int g_fileCount;
extern int g_fileCap;

typedef struct {
  jlong   handle;     // native dialog handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiDialogReg;

extern OsuiDialogReg *g_dialogs;   // dismiss callbacks, per dialog
extern int g_dialogCount;
extern int g_dialogCap;

typedef struct {
  jlong   handle;     // native alert handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiAlertReg;

extern OsuiAlertReg *g_alerts;   // button callbacks, per alert
extern int g_alertCount;
extern int g_alertCap;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiRatingReg;

extern OsuiRatingReg *g_ratings;   // rating-change callbacks, per rating control
extern int g_ratingCount;
extern int g_ratingCap;

typedef struct {
  jlong   handle;     // native timer handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiTimerReg;

extern OsuiTimerReg *g_ticks;   // tick callbacks, per timer
extern int g_tickCount;
extern int g_tickCap;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiKeyReg;

extern OsuiKeyReg *g_keys;   // key callbacks, per keyboard
extern int g_keyCount;
extern int g_keyCap;

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiFocusReg;

extern OsuiFocusReg *g_focuses;   // focus callbacks, per focus component
extern int g_focusCount;
extern int g_focusCap;

// The gestures a mouse component reports. A mouse component's one native
// callback carries all of them — the four pointer gestures plus the drop —
// and the fire dispatcher picks the matching method from the gesture kind.
#define OSUI_MOUSE_PRESS   0
#define OSUI_MOUSE_RELEASE 1
#define OSUI_MOUSE_MOVE    2
#define OSUI_MOUSE_DRAG    3

typedef struct {
  jlong   handle;     // native widget handle
  jclass  cls;        // JNI global ref of the callback's runtime class
  jobject callback;   // JNI global ref
} OsuiMouseReg;

extern OsuiMouseReg *g_mouses;   // mouse callbacks, per mouse component
extern int g_mouseCount;
extern int g_mouseCap;

// Combo-box selection resolutions queued on the main queue but not yet
// delivered. AppKit posts the selection-changed notification BEFORE it writes
// the new value into the combo box's `stringValue`, so the delegate cannot
// resolve the index synchronously and defers one turn of the main queue. The
// delegate raises this when it defers and the resolution lowers it when it
// fires; the simulate helper drains on it so callers observe the event
// synchronously. Only the main queue ever writes it.
extern volatile int g_pending_selections;

extern volatile int g_loopRunning;   // 1 while the event pump is live
extern volatile int g_loopEntered;   // 1 once the pump has started

/* Every window ever created, so the event pump can keep the app alive while a
 * window is up, and so window state can be inspected between calls. */
extern NSMutableArray *g_windows;

// ---------------------------------------------------------------------------
// Helpers shared by every widget
// ---------------------------------------------------------------------------

void osui_store_vm(JNIEnv *env);

// Run a block on the AppKit main thread synchronously.
void osui_on_main(void (^block)(void));

// Pump the main run loop until `cond` holds, or `timeout` seconds elapse.
//
// Animated AppKit state changes (miniaturise, deminiaturise) settle
// asynchronously: the state flag only flips once the animation has been
// serviced by the run loop. A caller that issued such a change and then asks
// `is...` on the same thread would otherwise observe the pre-change state, so
// the change functions drain the event queue here until the effect is visible
// (bounded, so a state the OS refuses to apply cannot wedge the caller).
void osui_pump_until(BOOL (^cond)(void), NSTimeInterval timeout);

// Safe jstring -> NSString conversion with a fallback for NULL.
NSString *osui_nsstring(JNIEnv *env, jstring s, const char *fallback);

// Remember a window so it can be inspected between calls.
void osui_track_window(NSWindow *win);

// How many tracked windows are currently on screen.
int osui_visible_window_count(void);

// The view a container parents its children into: a window's content view, or
// the container view itself when the parent is a panel / group box (an NSView
// subclass). Returns nil for a parent that is neither.
NSView *osui_container_view(id parent);

// Attach `view` to the parent container. A window parent gets the existing
// content-view behaviour (attach to the content view, or make `view` the
// content view when the window has none yet) so several widgets can coexist in
// one window; a panel / group box parent simply adopts `view` as a subview.
void osui_attach_view(id parent, NSView *view);

// osui.common.Alignment jniValue -> NSTextAlignment
NSTextAlignment osui_ns_text_alignment(jint alignment);

// NSTextAlignment -> osui.common.Alignment jniValue
jint osui_jni_text_alignment(NSTextAlignment alignment);

// osui.common.CheckState jniValue -> NSControlStateValue
NSInteger osui_ns_check_state(jint state);

// NSControlStateValue -> osui.common.CheckState jniValue
jint osui_jni_check_state(NSInteger state);

// Modifier bits, kept in lockstep with osui.common.KeyModifiers.
#define OSUI_KEY_SHIFT   1
#define OSUI_KEY_CONTROL 2
#define OSUI_KEY_ALT     4
#define OSUI_KEY_META    8

// osui.common.KeyModifiers bits -> NSEventModifierFlags (for synthesising).
NSEventModifierFlags osui_cocoa_modifiers(jint mods);

// NSEventModifierFlags -> osui.common.KeyModifiers bits (for reporting).
jint osui_key_modifiers(NSEventModifierFlags flags);

// ---------------------------------------------------------------------------
// Event dispatch — one per event kind, shared by every widget that reports it
// ---------------------------------------------------------------------------

void osui_fire_click(jlong handle);
void osui_fire_close(jlong handle);
void osui_fire_text_change(jlong handle, NSString *oldValue, NSString *newValue);
void osui_fire_toggle(jlong handle, jint oldState, jint newState);
void osui_fire_selection(jlong handle, jint index);
void osui_fire_activation(jlong handle, jint index);
void osui_fire_value_change(jlong handle, jdouble oldValue, jdouble newValue);
void osui_fire_date_change(jlong handle, jlong oldValue, jlong newValue);
void osui_fire_color_change(jlong handle,
    jdouble oR, jdouble oG, jdouble oB, jdouble oA,
    jdouble nR, jdouble nG, jdouble nB, jdouble nA);
void osui_fire_font_change(jlong handle, NSString *oldFamily, double oldSize,
    NSString *newFamily, double newSize);
void osui_fire_file_chosen(jlong handle, NSString *path);
void osui_fire_dialog_dismiss(jlong handle, jint code);
void osui_fire_alert_button(jlong handle, jint buttonIndex);
void osui_fire_rating(jlong handle, jint rating);
void osui_fire_tick(jlong handle);
void osui_fire_key(jlong handle, NSString *key, jint keyCode, jint modifiers,
    jboolean isDown);
void osui_fire_focus(jlong handle, jboolean focused);
void osui_fire_mouse(jlong handle, jdouble x, jdouble y, jint button,
    jint clickCount, jint modifiers, jint kind);
void osui_fire_drop(jlong handle, NSString *data);
void osui_fire_window_drop(jlong handle, NSString *data, jint x, jint y);

// The custom drag type IDE surfaces carry: the window's drop view registers
// for it and the drag writer writes the surface payload onto it. Shared by the
// mouse (drag initiation) and window (drop target) translation units.
NSString *osui_surface_drag_type(void);

// ---------------------------------------------------------------------------
// Notification observer for one text field
//
// `lastValue` remembers what the field held when the last change was reported:
// AppKit only tells us the new text, so the previous value has to be kept here
// in order to fill both fields of ValueChangeEvent.
//
// Lifetime: created with alloc/init and deliberately never released (this
// module is compiled without ARC, matching OsuiButtonTarget and
// OsuiWindowDelegate). It therefore outlives the field it observes.
//
// The search field's target (OsuiSearchTarget) subclasses this class, so the
// @interface must be visible to every translation unit.
// ---------------------------------------------------------------------------
@interface OsuiTextTarget : NSObject
{
  jlong handle;
}

-(instancetype)initWithHandle:(jlong)h value:(NSString *)v;
-(void)controlTextDidChange:(NSNotification *)note;

// Keeps the remembered value in step with the control after a programmatic
// write, which must NOT be reported as a user edit.
@property(nonatomic, copy) NSString *lastValue;
@end

// ---------------------------------------------------------------------------
// Declared here so the disposal module (osui_dispose.m) can reach them without
// a circular include. Definitions live in the widget translation units.
// ---------------------------------------------------------------------------

// The window subclass: the main window. The focusable flag is set from Scala.
@interface OsuiWindow : NSWindow
@property (nonatomic, assign) BOOL focusable;
@end

// The minimal NSDraggingInfo stand-in the simulate helpers drive the drop
// handlers with: it answers the one member the handler reads — a pasteboard
// carrying the payload. The pasteboard declares `type` (the string type for a
// mouse drop, the surface-drag type for a window drop) and carries the payload
// as its string. Created with alloc/init and released by the caller (this
// module is compiled without ARC).
@interface OsuiSimulatedDrag : NSObject
- (instancetype)initWithData:(NSString *)data type:(NSString *)type;
- (instancetype)initWithData:(NSString *)data type:(NSString *)type location:(NSPoint)location;
@end

// The timer's target: owns the GCD dispatch source. Kept alive by the
// never-release convention; the disposal module releases it.
@interface OsuiTimerTarget : NSObject
@property(nonatomic, assign) dispatch_source_t source;
@property(nonatomic, assign) jlong intervalMs;
@property(nonatomic, assign) BOOL running;
@end

// The radio group: owns the shared parent view, the group's action selector
// and the member buttons. Not a view itself. The disposal module releases it
// (and every member target first, each of which retains the group), so its
// dealloc must release what it owns.
@interface OsuiRadioGroup : NSObject
@property(nonatomic, retain) NSView *parent;
@property(nonatomic, assign) SEL action;
@property(nonatomic, retain) NSMutableArray *members;
- (instancetype)initWithParent:(NSView *)view action:(SEL)sel;
- (void)addMember:(NSButton *)button;
- (void)syncMemberStates;
@end

// The action target of one radio button: it retains the group, so the group's
// retain count only reaches zero once every member target is gone. Created
// with alloc/init and, until disposal, never released; the disposal module
// releases it when the group goes.
@interface OsuiRadioTarget : NSObject
{
  jlong handle;
}
- (instancetype)initWithHandle:(jlong)h state:(NSInteger)s;
- (void)osui_handleFire:(id)sender;
// The state the control held before the last reported change. Kept in step
// with the control by OsuiRadioGroup's syncMemberStates, because AppKit
// clears the other members silently.
@property(nonatomic) NSInteger lastState;
@property(nonatomic, retain) OsuiRadioGroup *group;
@end

#endif /* OSUI_INTERNAL_H */