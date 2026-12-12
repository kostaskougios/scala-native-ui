// Rating control — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Rating / star control (composite: a row of star buttons)
//
// AppKit has no dedicated rating control, so the bridge builds one from a row
// of star buttons inside a container view: the container is the widget on
// screen (geometry and visibility apply to it), and each star is an NSButton
// that reports its own click through the target/action mechanism. The target
// below owns the stars and the remembered rating, fires the Scala callback when
// the user rates, and redraws the stars to reflect the rating.
//
// Three behaviours shape the macOS module (the first two verified with a
// standalone probe):
//
//  1. The container is a plain NSView, which has no native disabled state, so
//     the user's enabled intent is applied to every star and remembered on the
//     target (the same trick the progress bar uses for its switch).
//  2. A star's click is identified by the star's `tag` (its 0-based index), so
//     one action method serves every star.
//  3. Re-rating the same value reports nothing: the target remembers the rating
//     and only reports a change, matching every other stateful widget's "a
//     programmatic write / re-pick stays silent" contract.
//
// The rating is carried as an Int (0 = unrated, 1..maxRating = that many stars
// lit); an out-of-range write is clamped into 0..maxRating.
//
// Lifetime: the target and the stars are created with alloc/init and
// deliberately never released (this module is compiled without ARC), so they
// outlive the container they serve. The container holds its subviews and the
// stars hold their target as weak `assign` references, so the never-released
// target is what keeps them alive.
// ---------------------------------------------------------------------------

@interface OsuiRatingTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h maxRating:(NSInteger)m;
- (void)starClicked:(id)sender;
- (void)osuiRedraw;

/// The number of stars the control displays; fixed at creation.
@property(nonatomic) NSInteger maxRating;
/// The rating the control currently holds; a click reports it and a
/// programmatic write keeps it in step.
@property(nonatomic) NSInteger rating;
/// The user's enabled intent; the container (a plain NSView) has no native
/// disabled state of its own, so it is applied to every star and remembered.
@property(nonatomic) BOOL enabled;
/// The star buttons, in order; the target redraws them to reflect the rating.
@property(nonatomic, retain) NSMutableArray<NSButton *> *stars;
@end

@implementation OsuiRatingTarget

- (instancetype)initWithHandle:(jlong)h maxRating:(NSInteger)m {
  if (self = [super init]) {
    self->handle = h;
    self.maxRating = m;
    self.rating = 0;          // a fresh control is unrated
    self.enabled = YES;
    _stars = [[NSMutableArray alloc] init];
  }
  return self;
}

// Releases what the target owns: the star buttons. The disposal module
// releases the target when the rating control is disposed.
- (void)dealloc {
  [_stars release];
  [super dealloc];
}

// AppKit calls this when the user clicks a star. The star's tag is its 0-based
// index, so the rating is the tag + 1. A re-rating of the same value reports
// nothing: the remembered rating only moves when the rating actually changes.
- (void)starClicked:(id)sender {
  NSButton *star = (NSButton *)sender;
  if (![star isKindOfClass:[NSButton class]]) return;
  NSInteger newRating = [star tag] + 1;
  if (newRating < 0) newRating = 0;
  if (newRating > self.maxRating) newRating = self.maxRating;
  if (newRating == self.rating) return;   // re-rating: the rating didn't move
  self.rating = newRating;
  [self osuiRedraw];
  osui_fire_rating(self->handle, (jint)newRating);
}

// Paints the stars: the first `rating` stars are lit, the rest are not.
- (void)osuiRedraw {
  for (NSButton *star in self.stars) {
    [star setTitle:([star tag] < self.rating) ? @"\u2605" : @"\u2606"];
  }
}

@end

// The target for the rating control with the given handle, or NULL. Must be
// called on the main thread (the dictionary is main-thread only), which is
// always the case inside an osui_on_main block.
static OsuiRatingTarget *osui_rating_target(jlong handle) {
  if (!g_ratingTargets) return NULL;
  OsuiRatingTarget *t = g_ratingTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiRatingTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// Rating control JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nRatingControlCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h, jint maxRating) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSView *container = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      container = [[NSView alloc] initWithFrame:frame];

      OsuiRatingTarget *target =
          [[OsuiRatingTarget alloc] initWithHandle:(jlong)(intptr_t)container
                                         maxRating:maxRating];

      // One star button per unit of rating, laid out left to right and
      // vertically centred. Each star's tag is its 0-based index, so one action
      // method serves every star. A fresh control is unrated, so every star
      // starts unlit.
      CGFloat starWidth = 24, starHeight = 20, gap = 4;
      CGFloat y0 = (frame.size.height - starHeight) / 2.0;
      for (NSInteger i = 0; i < maxRating; i++) {
        NSButton *star = [[NSButton alloc]
            initWithFrame:NSMakeRect(i * (starWidth + gap), y0, starWidth, starHeight)];
        [star setTitle:@"\u2606"];
        [star setButtonType:NSButtonTypeMomentaryChange];
        [star setBordered:NO];
        [star setTag:i];
        [star setTarget:target];
        [star setAction:@selector(starClicked:)];
        [container addSubview:star];
        [target.stars addObject:star];
      }

      if (!g_ratingTargets) g_ratingTargets = [[NSMutableDictionary alloc] init];
      g_ratingTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)container]] = target;

      osui_attach_view(parentView, container);
    }
  });
  return (jlong)(intptr_t)container;
}

// The rating the control currently holds: 0 = unrated, 1..maxRating = that
// many stars lit. Read straight off the target (which remembers it).
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nRatingControlGetRating(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block jint rating = 0;
  osui_on_main(^{
    OsuiRatingTarget *target = osui_rating_target(handle);
    if (target) rating = (jint)target.rating;
  });
  return rating;
}

// Sets the rating without firing an event: the target only reports a change
// when the user rates, so a programmatic write stays silent. An out-of-range
// rating is clamped into 0..maxRating (the behaviour every OS toolkit gives a
// rating control). The stars are redrawn to reflect the new rating.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetRating(JNIEnv *env, jobject thiz,
    jlong handle, jint rating) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiRatingTarget *target = osui_rating_target(handle);
      if (!target) return;
      NSInteger clamped = rating;
      if (clamped < 0) clamped = 0;
      if (clamped > target.maxRating) clamped = target.maxRating;
      target.rating = clamped;
      [target osuiRedraw];
    }
  });
}

// The container is a plain NSView, which has no native disabled state, so the
// user's enabled intent is applied to every star and remembered on the target
// (the same trick the progress bar uses for its switch).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiRatingTarget *target = osui_rating_target(handle);
      if (!target) return;
      target.enabled = (BOOL)enabled;
      for (NSButton *star in target.stars) {
        [star setEnabled:(BOOL)enabled];
      }
    }
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRatingControlIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  __block BOOL e = YES;
  osui_on_main(^{
    OsuiRatingTarget *target = osui_rating_target(handle);
    if (target) e = target.enabled;
  });
  return (jboolean)e;
}

// Visibility and geometry apply to the container: it is the widget on screen,
// so hiding or moving it hides or moves the whole row of stars.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)thiz;
  NSView *container = (NSView *)(intptr_t)handle;
  if (!container) return;
  osui_on_main(^{
    [container setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRatingControlIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSView *container = (NSView *)(intptr_t)handle;
  if (!container) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [container isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSView *container = (NSView *)(intptr_t)handle;
  if (!container) return;
  osui_on_main(^{
    [container setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSView *container = (NSView *)(intptr_t)handle;
  if (container) {
    osui_on_main(^{ frame = [container frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// Rating control: Scala rating callback registration
// ---------------------------------------------------------------------------
// Owns its own registration table and RatingCallback contract: a rating is
// neither a toggle nor a selection, so it routes through its own dispatch. At
// most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetRatingChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_ratingCount; i++) {
    if (g_ratings[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_ratings[slot].callback) (*env)->DeleteGlobalRef(env, g_ratings[slot].callback);
      if (g_ratings[slot].cls)      (*env)->DeleteGlobalRef(env, g_ratings[slot].cls);
      if (slot != g_ratingCount - 1) g_ratings[slot] = g_ratings[g_ratingCount - 1];
      memset(&g_ratings[g_ratingCount - 1], 0, sizeof(OsuiRatingReg));
      g_ratingCount--;
    }
  } else {
    if (slot < 0) {
      if (g_ratingCount == g_ratingCap) {
        int newCap = g_ratingCap ? g_ratingCap * 2 : 16;
        OsuiRatingReg *grown = (OsuiRatingReg *)realloc(g_ratings,
            (size_t)newCap * sizeof(OsuiRatingReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_ratings   = grown;
        g_ratingCap = newCap;
      }
      slot = g_ratingCount++;
      memset(&g_ratings[slot], 0, sizeof(OsuiRatingReg));
    }
    if (g_ratings[slot].callback) (*env)->DeleteGlobalRef(env, g_ratings[slot].callback);
    if (g_ratings[slot].cls)      (*env)->DeleteGlobalRef(env, g_ratings[slot].cls);
    g_ratings[slot].handle   = handle;
    g_ratings[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_ratings[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: rate `rating` stars as if the user clicked that star.
//
// This sends the star's real action to its real target — the same method
// AppKit sends when the user clicks a star — so registration and dispatch are
// genuinely exercised. The target's deduplication then reports the change (or
// stays silent for a re-rating), exactly as a real click would. A rating below
// 1 is raised to 1 and one above maxRating is lowered, since a user pick always
// lights at least one star. The whole path is synchronous, so the caller
// observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateRatingControlChange(JNIEnv *env, jobject thiz,
    jlong handle, jint rating) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    @autoreleasepool {
      OsuiRatingTarget *target = osui_rating_target(handle);
      if (!target) return;
      if ([target.stars count] == 0) return;
      // A user pick always lights at least one star; clamp the simulated
      // rating into 1..maxRating.
      NSInteger r = rating;
      if (r < 1) r = 1;
      if (r > target.maxRating) r = target.maxRating;
      NSButton *star = [target.stars objectAtIndex:(NSUInteger)(r - 1)];
      [target starClicked:star];
    }
  });
}

