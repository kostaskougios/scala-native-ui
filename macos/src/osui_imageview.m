// Image / icon view — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Image / icon view (NSImageView)
//
// The image view shows an image and — unlike a plain NSImageView, which ignores
// the mouse — reports a click. Two pieces make that work:
//
//   * OsuiImageView subclasses NSImageView and overrides mouseUp: to send the
//     control's action, so a click on the icon reaches the target. A standalone
//     probe confirmed a plain NSImageView does NOT fire on click and that this
//     subclass does, via sendAction:to:from:.
//   * The value is the image's BYTES. Re-encoding a decoded NSImage is not
//     byte-stable (a probe confirmed a PNG re-extracted from the view differs
//     from the bytes it was set with), so the original bytes are kept on the
//     view and echoed back verbatim — `image` round-trips exactly, the same way
//     the tree echoes back the labels it was given.
//
// The click shares the dispatch the button and search field already use
// (osui_fire_click / the g_cbs table / ActionCallback), keyed by native handle,
// so no new dispatch is introduced. The view is attached directly (it scales its
// image rather than scrolling), so geometry and visibility apply to it itself.
// ---------------------------------------------------------------------------

// The image view: an NSImageView that reports a click and remembers the exact
// bytes it was given.
@interface OsuiImageView : NSImageView
{
}

/// The image's original bytes, kept so `image` round-trips exactly.
@property(nonatomic, retain) NSData *data;

@end

@implementation OsuiImageView

// Releases the image data this view owns. The disposal module releases the
// view when the image view is disposed; the data goes with it.
- (void)dealloc {
  [_data release];
  [super dealloc];
}

// A click on the icon sends the control's action, the way a button's does. A
// plain NSImageView ignores the mouse, so without this override nothing would
// ever fire.
- (void)mouseUp:(NSEvent *)event {
  [super mouseUp:event];
  if (self.target && self.action) {
    [[NSApplication sharedApplication] sendAction:self.action to:self.target
        from:self];
  }
}

@end

// The action target: a click fires the shared click dispatch, exactly as the
// button's target does. Created with alloc/init and deliberately never released
// (this module is compiled without ARC), so it outlives the view it serves.
@interface OsuiImageViewTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h;

@end

@implementation OsuiImageViewTarget

- (instancetype)initWithHandle:(jlong)h {
  if (self = [super init]) { self->handle = h; }
  return self;
}

- (void)fire:(id)sender {
  (void)sender;
  osui_fire_click(self->handle);
}

@end

// ---------------------------------------------------------------------------
// Image view JNI functions
// ---------------------------------------------------------------------------
// The image view starts with no image; the bytes arrive right after creation
// (which is also how a later change arrives).
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nImageViewCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiImageView *imageView = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      imageView = [[OsuiImageView alloc] initWithFrame:frame];

      OsuiImageViewTarget *target =
          [[OsuiImageViewTarget alloc] initWithHandle:(jlong)(intptr_t)imageView];
      [imageView setTarget:target];
      [imageView setAction:@selector(fire:)];

      // The view scales its image rather than scrolling, so it is attached
      // directly; geometry and visibility apply to it itself.
      osui_attach_view(parentView, imageView);
    }
  });
  return (jlong)(intptr_t)imageView;
}

// Replaces the displayed image. `bytes` is the encoded image data (e.g. PNG);
// the original bytes are kept so `image` round-trips exactly. An empty array
// clears the image. The Java array is read on this thread (the JNI env belongs
// to it) and copied into an immutable NSData, which is handed to the view on the
// main thread.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nImageViewSetImage(JNIEnv *env, jobject thiz,
    jlong handle, jbyteArray bytes) {
  (void)thiz;
  osui_store_vm(env);
  OsuiImageView *imageView = (OsuiImageView *)(intptr_t)handle;
  if (!imageView) return;

  jsize len = bytes ? (*env)->GetArrayLength(env, bytes) : 0;
  NSData *data = nil;
  if (len > 0) {
    jbyte *buf = (*env)->GetByteArrayElements(env, bytes, NULL);
    if (buf) {
      data = [NSData dataWithBytes:(const void *)buf length:(NSUInteger)len];
      (*env)->ReleaseByteArrayElements(env, bytes, buf, JNI_ABORT);
    }
  }
  if (!data) data = [NSData data];

  osui_on_main(^{
    @autoreleasepool {
      imageView.data = data;
      if (len > 0) {
        NSImage *image = [[NSImage alloc] initWithData:data];
        [imageView setImage:image];
        [image release];   // balance the alloc; the view holds its own reference
      } else {
        [imageView setImage:nil];
      }
    }
  });
}

// Returns the image's current bytes — the exact bytes it was last given (an
// empty array when no image is set). The bytes are read on the main thread
// (AppKit is not thread-safe) and copied here.
JNIEXPORT jbyteArray JNICALL Java_osui_macos_JniBridge_nImageViewGetImage(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  OsuiImageView *imageView = (OsuiImageView *)(intptr_t)handle;
  __block NSData *data = nil;
  if (imageView) {
    osui_on_main(^{ data = imageView.data; });
  }

  jsize len = data ? (jsize)[data length] : 0;
  jbyteArray result = (*env)->NewByteArray(env, len);
  if (result && len > 0) {
    (*env)->SetByteArrayRegion(env, result, 0, len, (const jbyte *)[data bytes]);
  }
  return result;
}

// The image view is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nImageViewSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return;
  osui_on_main(^{
    [control setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nImageViewIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [control isEnabled]; });
  return (jboolean)e;
}

// Visibility and geometry apply to the view itself (it is attached directly).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nImageViewSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nImageViewIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [view isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nImageViewSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nImageViewGetBounds(JNIEnv *env, jobject thiz,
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