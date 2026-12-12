// Canvas — a custom drawing surface, part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// Canvas (a self-painting NSControl)
//
// The canvas renders a sequence of drawing commands (CanvasCommand in Scala):
//
//   * The value is the commands' ENCODED form: a stream of fixed-size records
//     (an opcode byte, then the shape's coordinates and colour as native-order
//     IEEE-754 doubles, then a filled flag for rect/oval). The Scala layer owns
//     the codec; this module stores the encoded bytes VERBATIM — so `commands`
//     echoes them back exactly, the same trick the image view uses — and parses
//     them in drawRect: to paint.
//
//   * The record layout (kept in lockstep with the Scala codec):
//       0x01 LINE: x1, y1, x2, y2, r, g, b, a                (65 bytes)
//       0x02 RECT: x, y, w, h, r, g, b, a, filled            (66 bytes)
//       0x03 OVAL: x, y, w, h, r, g, b, a, filled            (66 bytes)
//     The transport is same-host, so the native-order doubles are exact. A
//     malformed or unknown record stops painting (the rest is ignored) — the
//     same rule the Scala decoder follows.
//
//   * The base is NSControl (not a bare NSView) so the enabled switch is the
//     control's own, like every other widget here. A canvas carries no events
//     of its own — it is a pure display surface — so no target or callback
//     machinery is introduced.
//
//   * In a running app AppKit paints via its deferred display. The force-render
//     helper calls drawRect: directly instead: a probe confirmed AppKit never
//     paints without a run loop (displayIfNeeded / display / updateWindows all
//     leave drawRect: uninvoked), while a direct call is deterministic.
// ---------------------------------------------------------------------------

// The canvas: an NSControl that paints its commands in drawRect: and counts
// the paints.
@interface OsuiCanvas : NSControl
{
}

/// The commands' encoded bytes, kept verbatim so `commands` round-trips.
@property(nonatomic, retain) NSData *data;

/// How many times drawRect: has run; the force-render helper reports it.
@property(nonatomic) NSInteger renderCount;

@end

@implementation OsuiCanvas

// Releases the image data this view owns. The disposal module releases the
// view when the canvas is disposed; the data goes with it.
- (void)dealloc {
  [_data release];
  [super dealloc];
}

// Paint the commands: parse the record stream and stroke/fill each shape.
- (void)drawRect:(NSRect)dirtyRect {
  [super drawRect:dirtyRect];
  self.renderCount += 1;

  const uint8_t *bytes = (const uint8_t *)self.data.bytes;
  NSUInteger len = self.data.length;
  NSUInteger off = 0;
  while (off < len) {
    uint8_t op = bytes[off];
    off += 1;
    if (op == 0x01 && off + 64 <= len) {
      // LINE: four coordinates, then the colour — eight doubles.
      double c[8];
      memcpy(c, bytes + off, 64);
      off += 64;
      NSColor *color = [NSColor colorWithSRGBRed:c[4] green:c[5] blue:c[6] alpha:c[7]];
      [color set];
      NSBezierPath *path = [NSBezierPath bezierPath];
      [path moveToPoint:NSMakePoint(c[0], c[1])];
      [path lineToPoint:NSMakePoint(c[2], c[3])];
      [path stroke];
    } else if ((op == 0x02 || op == 0x03) && off + 65 <= len) {
      // RECT / OVAL: the rect, then the colour, then the filled flag.
      double c[8];
      memcpy(c, bytes + off, 64);
      off += 64;
      uint8_t filled = bytes[off];
      off += 1;
      NSRect rect = NSMakeRect(c[0], c[1], c[2], c[3]);
      NSBezierPath *path = (op == 0x02)
          ? [NSBezierPath bezierPathWithRect:rect]
          : [NSBezierPath bezierPathWithOvalInRect:rect];
      NSColor *color = [NSColor colorWithSRGBRed:c[4] green:c[5] blue:c[6] alpha:c[7]];
      [color set];
      if (filled) {
        [path fill];
      } else {
        [path stroke];
      }
    } else {
      // Malformed or unknown record: stop painting, ignore the rest.
      break;
    }
  }
}

@end

// ---------------------------------------------------------------------------
// Canvas JNI functions
// ---------------------------------------------------------------------------
// The canvas starts with no commands; the encoded stream arrives right after
// creation (which is also how a later replacement arrives).
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nCanvasCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block OsuiCanvas *canvas = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      canvas = [[OsuiCanvas alloc] initWithFrame:frame];

      // The canvas is attached directly (it IS the drawing surface, not a
      // scrolling widget), so geometry and visibility apply to it itself.
      osui_attach_view(parentView, canvas);
    }
  });
  return (jlong)(intptr_t)canvas;
}

// Replaces the drawing. `bytes` is the encoded command stream (the Scala
// codec's output); the original bytes are kept so `commands` round-trips
// exactly. An empty array clears the drawing. The Java array is read on this
// thread (the JNI env belongs to it) and copied into an immutable NSData,
// which is handed to the canvas on the main thread; a write schedules a
// repaint.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCanvasSetCommands(JNIEnv *env, jobject thiz,
    jlong handle, jbyteArray bytes) {
  (void)thiz;
  osui_store_vm(env);
  OsuiCanvas *canvas = (OsuiCanvas *)(intptr_t)handle;
  if (!canvas) return;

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
      canvas.data = data;
      [canvas setNeedsDisplay:YES];
    }
  });
}

// Returns the commands' current bytes — the exact bytes they were last given
// (an empty array when nothing is set). The bytes are read on the main thread
// (AppKit is not thread-safe) and copied here.
JNIEXPORT jbyteArray JNICALL Java_osui_macos_JniBridge_nCanvasGetCommands(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  OsuiCanvas *canvas = (OsuiCanvas *)(intptr_t)handle;
  __block NSData *data = nil;
  if (canvas) {
    osui_on_main(^{ data = canvas.data; });
  }

  jsize len = data ? (jsize)[data length] : 0;
  jbyteArray result = (*env)->NewByteArray(env, len);
  if (result && len > 0) {
    (*env)->SetByteArrayRegion(env, result, 0, len, (const jbyte *)[data bytes]);
  }
  return result;
}

// Test helper: force one synchronous paint — drawRect: is called directly,
// because a probe confirmed AppKit's deferred display never runs without a run
// loop — and report the cumulative paint count.
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nCanvasForceRender(JNIEnv *env, jobject thiz,
    jlong handle) {
  (void)env;
  (void)thiz;
  OsuiCanvas *canvas = (OsuiCanvas *)(intptr_t)handle;
  if (!canvas) return 0;
  __block NSInteger count = 0;
  osui_on_main(^{
    @autoreleasepool {
      [canvas drawRect:[canvas bounds]];
      count = canvas.renderCount;
    }
  });
  return (jint)count;
}

// The canvas is an NSControl, so it carries its own enabled switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCanvasSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled) {
  (void)env;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return;
  osui_on_main(^{
    [control setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCanvasIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSControl *control = (NSControl *)(intptr_t)handle;
  if (!control) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [control isEnabled]; });
  return (jboolean)e;
}

// Visibility and geometry apply to the canvas itself (it is attached directly).
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCanvasSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCanvasIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [view isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCanvasSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h) {
  (void)env;
  NSView *view = (NSView *)(intptr_t)handle;
  if (!view) return;
  osui_on_main(^{
    [view setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCanvasGetBounds(JNIEnv *env, jobject thiz,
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