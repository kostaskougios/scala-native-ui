// Stack — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Stack / card layout target
//
// The NSStackView is an NSView, not an NSControl, so it has no native disabled
// state of its own. The user's enabled intent is therefore remembered on this
// target and round-tripped (the same trick the panel and progress bar use for
// their switches). The selected card index is remembered here too, because
// AppKit exposes no selection accessor on a stack view.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the stack it
// serves.
// ---------------------------------------------------------------------------

@interface OsuiStackTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

/// The user's enabled intent; the stack has no native switch to apply it to.
@property(nonatomic) BOOL userEnabled;
/// The index of the card currently shown, or -1 when no card is shown.
@property(nonatomic) NSInteger selectedIndex;
@end

@implementation OsuiStackTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) {
    self->handle = h;
    _userEnabled = YES;
    _selectedIndex = -1;
  }
  return self;
}

@end

// The target for the stack with the given handle, or NULL. Must be called on
// the main thread (the dictionary is main-thread only), which is always the
// case inside an osui_on_main block.
static OsuiStackTarget *osui_stack_target(jlong handle) {
  if (!g_stackTargets) return NULL;
  OsuiStackTarget *t = g_stackTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiStackTarget class]] ? t : NULL;
}

// Show the card at `index` and hide every other card. An index of -1 (or one
// outside the card range) hides every card. Must be called on the main thread.
static void osui_stack_apply(NSStackView *stack, OsuiStackTarget *target) {
  if (!stack) return;
  NSInteger selected = target ? target.selectedIndex : -1;
  NSArray<NSView *> *cards = [stack arrangedSubviews];
  for (NSInteger i = 0; i < (NSInteger)cards.count; i++) {
    [cards[i] setHidden:(i != selected)];
  }
}

// The key a card's fill constraints are stored under on the card itself.
static const void *kOsuiStackCardFill = &kOsuiStackCardFill;

// Constrain `card` so it exactly fills `stack`. NSStackView is an Auto Layout
// container and ignores a card's frame, so without these constraints a plain
// NSBox card collapses to its (tiny) intrinsic content size and switching cards
// has no visible effect. NSLayoutConstraint holds its items with `assign` (not
// retain), so storing the constraints on the card creates no retain cycle. The
// constraints are stored on the card so they can be released on removal. Must
// be called on the main thread.
static void osui_stack_card_fill(NSStackView *stack, NSView *card) {
  [card setTranslatesAutoresizingMaskIntoConstraints:NO];
  NSLayoutConstraint *width = [NSLayoutConstraint
      constraintWithItem:card attribute:NSLayoutAttributeWidth
              relatedBy:NSLayoutRelationEqual
                 toItem:stack attribute:NSLayoutAttributeWidth
              multiplier:1.0 constant:0];
  NSLayoutConstraint *height = [NSLayoutConstraint
      constraintWithItem:card attribute:NSLayoutAttributeHeight
              relatedBy:NSLayoutRelationEqual
                 toItem:stack attribute:NSLayoutAttributeHeight
              multiplier:1.0 constant:0];
  width.active = YES;
  height.active = YES;
  objc_setAssociatedObject(card, kOsuiStackCardFill, @[width, height],
                           OBJC_ASSOCIATION_RETAIN_NONATOMIC);
}

// Deactivate and forget the fill constraints stored on `card` (added by
// osui_stack_card_fill). Must be called on the main thread.
static void osui_stack_card_release(NSView *card) {
  NSArray<NSLayoutConstraint *> *constraints =
      objc_getAssociatedObject(card, kOsuiStackCardFill);
  for (NSLayoutConstraint *constraint in constraints) {
    constraint.active = NO;
  }
  objc_setAssociatedObject(card, kOsuiStackCardFill, nil,
                           OBJC_ASSOCIATION_RETAIN_NONATOMIC);
}

// Parent `view` into `stack` as a hidden card. A no-op if the view is already
// an arranged card of the stack. Must be called on the main thread.
static void osui_stack_add_card(NSStackView *stack, NSView *view) {
  if (!stack || !view) return;
  if ([stack.arrangedSubviews indexOfObject:view] != NSNotFound) return;
  // Detach the view from any previous parent so the stack can adopt it.
  [view removeFromSuperview];
  [stack addArrangedSubview:view];
  // The stack view ignores the card's frame, so give it explicit width/height
  // constraints so it fills the stack (otherwise it collapses to its intrinsic
  // size and switching cards is invisible).
  osui_stack_card_fill(stack, view);
  // A card starts hidden until the stack selects it.
  [view setHidden:YES];
}

// ---------------------------------------------------------------------------
// Stack (NSStackView card container)
//
// A stack is a container that shows exactly one of its children (a card) at a
// time. It is an NSStackView placed inside a window (or another container) that
// adopts child widgets as arranged subviews, of which exactly one is shown. It
// fires no events of its own — switching a card is a layout action, not a user
// gesture the stack reports. The handle is the NSStackView.
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nStackCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSStackView *stack = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      stack = [[NSStackView alloc] initWithFrame:frame];
      [stack setOrientation:NSUserInterfaceLayoutOrientationVertical];
      // A card stack shows one card at a time: no spacing and no insets, so the
      // shown card fills the stack.
      [stack setSpacing:0];
      [stack setEdgeInsets:NSEdgeInsetsMake(0, 0, 0, 0)];

      OsuiStackTarget *target =
          [[OsuiStackTarget alloc] initWithHandle:(jlong)(intptr_t)stack];
      if (!g_stackTargets) g_stackTargets = [[NSMutableDictionary alloc] init];
      g_stackTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)stack]] = target;

      osui_attach_view(parentView, stack);
    }
  });
  return (jlong)(intptr_t)stack;
}

// Parent `card` into the stack as a hidden card. Idempotent: a card that is
// already an arranged card of the stack is left alone.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackAddCard(JNIEnv *env, jobject thiz,
    jlong handle, jlong card) {
  (void)env;
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)card;
  if (!stack || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      osui_stack_add_card(stack, view);
    }
  });
}

// Detach `card` from the stack and re-sync the remembered selection: removing
// the shown card leaves no card shown, and removing a card before the shown one
// shifts the shown index down by one.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackRemoveCard(JNIEnv *env, jobject thiz,
    jlong handle, jlong card) {
  (void)env;
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  NSView *view = (NSView *)(intptr_t)card;
  if (!stack || !view) return;
  osui_on_main(^{
    @autoreleasepool {
      NSArray<NSView *> *cards = [stack arrangedSubviews];
      NSInteger idx = [cards indexOfObject:view];
      if (idx == NSNotFound) return;   // not a card of this stack
      OsuiStackTarget *target = osui_stack_target(handle);
      [stack removeArrangedSubview:view];
      osui_stack_card_release(view);   // drop the fill constraints
      [view removeFromSuperview];
      if (target) {
        if (target.selectedIndex == idx) {
          target.selectedIndex = -1;          // the shown card is gone
        } else if (target.selectedIndex > idx) {
          target.selectedIndex -= 1;          // the shown card shifted down
        }
        osui_stack_apply(stack, target);
      }
    }
  });
}

JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nStackGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block jint idx = -1;
  osui_on_main(^{
    OsuiStackTarget *target = osui_stack_target(handle);
    idx = target ? (jint)target.selectedIndex : -1;
  });
  return idx;
}

// An out-of-range index is ignored, leaving the selection untouched.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetSelectedIndex(JNIEnv *env, jobject thiz,
    jlong handle, jint index) {
  (void)env;
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  if (!stack) return;
  osui_on_main(^{
    @autoreleasepool {
      OsuiStackTarget *target = osui_stack_target(handle);
      if (!target) return;
      NSInteger count = (NSInteger)[stack.arrangedSubviews count];
      if (index < 0 || index >= count) return;   // out of range: ignore
      target.selectedIndex = index;
      osui_stack_apply(stack, target);
    }
  });
}

// The stack has no native enabled state (it is an NSView, not an NSControl),
// so `enabled` is the user intent remembered on the target.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiStackTarget *target = osui_stack_target(handle);
    if (target) target.userEnabled = (enabled ? YES : NO);
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nStackIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiStackTarget *target = osui_stack_target(handle);
    e = target ? target.userEnabled : YES;
  });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  if (!stack) return;
  osui_on_main(^{
    [stack setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nStackIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  if (!stack) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [stack isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  if (!stack) return;
  osui_on_main(^{
    [stack setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSStackView *stack = (NSStackView *)(intptr_t)handle;
  if (stack) {
    osui_on_main(^{ frame = [stack frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

