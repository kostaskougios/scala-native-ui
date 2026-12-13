// File chooser and folder chooser — part of the os-ui macOS native module.
//
// Shared state, helpers and event dispatch come from osui_internal.h;
// the JNI entry points declared in osui_jni.h are defined below.

#include "osui_internal.h"
#include "osui_jni.h"

// ---------------------------------------------------------------------------
// File chooser (open/save panels)
//
// AppKit has no embedded file-chooser control either: the chooser is the open
// panel, opened on demand. The bridge pairs two objects behind one `jlong`
// handle, the same shape as the font chooser:
//
//   * the visible control — an `NSButton` that shows the picked path (or a
//     "Choose..." placeholder while nothing has been picked) and opens the
//     panel when clicked;
//   * OsuiFileChooserTarget — owns the picked path and fires the Scala callback.
//
// The panel is modal and driven by the user, so a real pick cannot be exercised
// headlessly; `Ui.simulateFileChooserChange` routes a path through the same
// target method the panel's result would, so registration and dispatch are
// genuinely exercised. A programmatic write updates the path silently.
//
// Lifetime: the target is created with alloc/init and deliberately never
// released (this module is compiled without ARC), so it outlives the chooser it
// serves. The button holds its target as a weak `assign` reference, so the
// never-released target is what keeps it alive.
// ---------------------------------------------------------------------------

// The button's title: the picked path, or a placeholder while nothing has been
// picked.
static NSString *osui_file_title(NSString *path) {
  return (path && [path length] > 0) ? path : @"Choose...";
}

@interface OsuiFileChooserTarget : NSObject
{
  jlong handle;
}

- (instancetype)initWithHandle:(jlong)h path:(NSString *)p foldersOnly:(BOOL)folders
                      saveOnly:(BOOL)save;

/// The path of the file that was picked; the empty string before anything has.
@property(nonatomic, copy) NSString *path;

/// Whether the panel picks directories instead of files.
@property(nonatomic) BOOL foldersOnly;

/// Whether the panel is a save panel instead of an open panel.
@property(nonatomic) BOOL saveOnly;

/// The button's action: open the panel, and route its result through
/// `osuiHandleChosenPath:`.
- (void)osuiOpenChooser:(id)sender;

/// Route a picked path through the control: remember it, show it, and report it.
- (void)osuiHandleChosenPath:(NSString *)path;
@end

@implementation OsuiFileChooserTarget

- (instancetype)initWithHandle:(jlong)h path:(NSString *)p foldersOnly:(BOOL)folders
                      saveOnly:(BOOL)save {
  if (self = [super init]) {
    self->handle = h;
    _path = [p copy];   // `copy` property: retained for the chooser's lifetime
    _foldersOnly = folders;
    _saveOnly = save;
  }
  return self;
}

// Releases what the target owns: the remembered path. The disposal module
// releases the target when the file chooser is disposed.
- (void)dealloc {
  [_path release];
  [super dealloc];
}

- (void)osuiOpenChooser:(id)sender {
  if (self.saveOnly) {
    // The save panel: same modal flow, same result routing — only the panel
    // differs. An existing path pre-fills the name field.
    NSSavePanel *panel = [NSSavePanel savePanel];   // autoreleased; we do not own it
    if (self.path.length > 0) [panel setNameFieldStringValue:self.path];
    NSInteger result = [panel runModal];
    if (result == NSModalResponseOK) {
      NSURL *url = [panel URL];
      if (url) {
        NSString *chosen = [url path];
        if (chosen) [self osuiHandleChosenPath:chosen];
      }
    }
    return;
  }
  NSOpenPanel *panel = [NSOpenPanel openPanel];   // autoreleased; we do not own it
  [panel setCanChooseFiles:!self.foldersOnly];
  [panel setCanChooseDirectories:self.foldersOnly];
  NSInteger result = [panel runModal];
  if (result == NSModalResponseOK) {
    NSURL *url = [[panel URLs] firstObject];
    if (url) {
      NSString *chosen = [url path];
      if (chosen) [self osuiHandleChosenPath:chosen];
    }
  }
}

- (void)osuiHandleChosenPath:(NSString *)path {
  NSButton *button = (NSButton *)(intptr_t)self->handle;
  [button setTitle:osui_file_title(path)];
  self.path = path;
  osui_fire_file_chosen(self->handle, path);
}

@end

// The target for the file chooser with the given handle, or NULL. Must be
// called on the main thread (the dictionary is main-thread only), which is
// always the case inside an osui_on_main block.
static OsuiFileChooserTarget *osui_file_target(jlong handle) {
  if (!g_fileTargets) return NULL;
  OsuiFileChooserTarget *t = g_fileTargets[[NSNumber numberWithLongLong:handle]];
  return [t isKindOfClass:[OsuiFileChooserTarget class]] ? t : NULL;
}

// ---------------------------------------------------------------------------
// File chooser JNI functions
// ---------------------------------------------------------------------------
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFileChooserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSButton *chooser = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      // A fresh chooser holds no file yet, so its button shows the placeholder.
      NSString *path = @"";
      NSButton *button = [[NSButton alloc] initWithFrame:frame];
      [button setTitle:osui_file_title(path)];
      OsuiFileChooserTarget *target = [[OsuiFileChooserTarget alloc]
          initWithHandle:(jlong)(intptr_t)button path:path foldersOnly:NO saveOnly:NO];
      [button setTarget:target];
      [button setAction:@selector(osuiOpenChooser:)];

      if (!g_fileTargets) g_fileTargets = [[NSMutableDictionary alloc] init];
      g_fileTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)button]] = target;

      osui_attach_view(parentView, button);
      chooser = button;
    }
  });
  return (jlong)(intptr_t)chooser;
}

// The folder chooser: the same control, but its panel picks directories instead
// of files. Everything else (path, enabled, visibility, bounds, the
// file-chosen callback, showChooser) is shared with the file chooser, so only
// creation differs.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFolderChooserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSButton *chooser = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      // A fresh chooser holds no folder yet, so its button shows the placeholder.
      NSString *path = @"";
      NSButton *button = [[NSButton alloc] initWithFrame:frame];
      [button setTitle:osui_file_title(path)];
      OsuiFileChooserTarget *target = [[OsuiFileChooserTarget alloc]
          initWithHandle:(jlong)(intptr_t)button path:path foldersOnly:YES saveOnly:NO];
      [button setTarget:target];
      [button setAction:@selector(osuiOpenChooser:)];

      if (!g_fileTargets) g_fileTargets = [[NSMutableDictionary alloc] init];
      g_fileTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)button]] = target;

      osui_attach_view(parentView, button);
      chooser = button;
    }
  });
  return (jlong)(intptr_t)chooser;
}

// The save chooser: the same control, but its panel is a save panel. Like the
// folder chooser, everything else (path, enabled, visibility, bounds, the
// file-chosen callback, showChooser) is shared with the file chooser, so only
// creation differs.
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSaveChooserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h) {
  (void)thiz;
  osui_store_vm(env);
  id parentView = (id)(intptr_t)parent;
  __block NSButton *chooser = nil;
  osui_on_main(^{
    @autoreleasepool {
      NSRect frame = NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h);
      // A fresh chooser holds no file yet, so its button shows the placeholder.
      NSString *path = @"";
      NSButton *button = [[NSButton alloc] initWithFrame:frame];
      [button setTitle:osui_file_title(path)];
      OsuiFileChooserTarget *target = [[OsuiFileChooserTarget alloc]
          initWithHandle:(jlong)(intptr_t)button path:path foldersOnly:NO saveOnly:YES];
      [button setTarget:target];
      [button setAction:@selector(osuiOpenChooser:)];

      if (!g_fileTargets) g_fileTargets = [[NSMutableDictionary alloc] init];
      g_fileTargets[[NSNumber numberWithLongLong:(jlong)(intptr_t)button]] = target;

      osui_attach_view(parentView, button);
      chooser = button;
    }
  });
  return (jlong)(intptr_t)chooser;
}

// A programmatic write is silent (the panel is not involved), but the path still
// has to follow the control so a later read — and the next pick's button title —
// reflect it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetPath(JNIEnv *env, jobject thiz,
    jlong handle, jstring path) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsPath = osui_nsstring(env, path, "");
  osui_on_main(^{
    OsuiFileChooserTarget *target = osui_file_target(handle);
    if (!target) return;
    target.path = nsPath;
    NSButton *button = (NSButton *)(intptr_t)handle;
    [button setTitle:osui_file_title(nsPath)];
  });
}

JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nFileChooserGetPath(JNIEnv *env,
    jobject thiz, jlong handle) {
  __block NSString *path = @"";
  osui_on_main(^{
    OsuiFileChooserTarget *target = osui_file_target(handle);
    if (target) path = target.path;
  });
  if (!path) path = @"";
  return (*env)->NewStringUTF(env, [path UTF8String]);
}

// The chooser is a button, i.e. an NSControl, so it carries its own enabled
// switch.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled) {
  (void)env;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setEnabled:(BOOL)enabled];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFileChooserIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL e = YES;
  osui_on_main(^{ e = [button isEnabled]; });
  return (jboolean)e;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible) {
  (void)env;
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setHidden:!(BOOL)visible];
  });
}

JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFileChooserIsVisible(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return JNI_FALSE;
  __block BOOL hidden = YES;
  osui_on_main(^{ hidden = [button isHidden]; });
  return (jboolean)!hidden;
}

JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h) {
  (void)thiz;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (!button) return;
  osui_on_main(^{
    [button setFrame:NSMakeRect((CGFloat)x, (CGFloat)y, (CGFloat)w, (CGFloat)h)];
  });
}

// Writes {x, y, width, height} into the supplied 4-element int array.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out) {
  (void)thiz;
  if (!out) return;
  if ((*env)->GetArrayLength(env, out) < 4) return;

  __block NSRect frame = NSZeroRect;
  NSButton *button = (NSButton *)(intptr_t)handle;
  if (button) {
    osui_on_main(^{ frame = [button frame]; });
  }

  jint buf[4];
  buf[0] = (jint)frame.origin.x;
  buf[1] = (jint)frame.origin.y;
  buf[2] = (jint)frame.size.width;
  buf[3] = (jint)frame.size.height;
  (*env)->SetIntArrayRegion(env, out, 0, 4, buf);
}

// ---------------------------------------------------------------------------
// File chooser: Scala file-chosen callback registration
// ---------------------------------------------------------------------------
// At most one registration per native handle; a NULL callback removes it.
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetFileChosenCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  osui_store_vm(env);

  pthread_mutex_lock(&g_lock);

  int slot = -1;
  for (int i = 0; i < g_fileCount; i++) {
    if (g_files[i].handle == handle) { slot = i; break; }
  }

  if (callback == NULL) {
    if (slot >= 0) {
      if (g_files[slot].callback) (*env)->DeleteGlobalRef(env, g_files[slot].callback);
      if (g_files[slot].cls)      (*env)->DeleteGlobalRef(env, g_files[slot].cls);
      if (slot != g_fileCount - 1) g_files[slot] = g_files[g_fileCount - 1];
      memset(&g_files[g_fileCount - 1], 0, sizeof(OsuiFileReg));
      g_fileCount--;
    }
  } else {
    if (slot < 0) {
      if (g_fileCount == g_fileCap) {
        int newCap = g_fileCap ? g_fileCap * 2 : 16;
        OsuiFileReg *grown = (OsuiFileReg *)realloc(g_files,
            (size_t)newCap * sizeof(OsuiFileReg));
        if (!grown) { pthread_mutex_unlock(&g_lock); return; }
        g_files   = grown;
        g_fileCap = newCap;
      }
      slot = g_fileCount++;
      memset(&g_files[slot], 0, sizeof(OsuiFileReg));
    }
    if (g_files[slot].callback) (*env)->DeleteGlobalRef(env, g_files[slot].callback);
    if (g_files[slot].cls)      (*env)->DeleteGlobalRef(env, g_files[slot].cls);
    g_files[slot].handle   = handle;
    g_files[slot].callback = (*env)->NewGlobalRef(env, callback);
    g_files[slot].cls = (jclass)(*env)->NewGlobalRef(env,
        (*env)->GetObjectClass(env, callback));
  }

  pthread_mutex_unlock(&g_lock);
}

// ---------------------------------------------------------------------------
// Test helper: pick `path` as if the user chose it.
//
// This routes the path through the same target method the open panel's result
// would, so registration and dispatch are genuinely exercised. The whole path is
// synchronous, so the caller observes the event before this function returns.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateFileChooserChange(JNIEnv *env,
    jobject thiz, jlong handle, jstring path) {
  (void)thiz;
  osui_store_vm(env);
  NSString *nsPath = osui_nsstring(env, path, "");
  osui_on_main(^{
    @autoreleasepool {
      OsuiFileChooserTarget *target = osui_file_target(handle);
      if (!target) return;
      [target osuiHandleChosenPath:nsPath];
    }
  });
}

// ---------------------------------------------------------------------------
// File chooser: open the toolkit's file chooser.
// ---------------------------------------------------------------------------
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserShowChooser(JNIEnv *env,
    jobject thiz, jlong handle) {
  (void)thiz;
  osui_store_vm(env);
  osui_on_main(^{
    OsuiFileChooserTarget *target = osui_file_target(handle);
    if (!target) return;
    [target osuiOpenChooser:nil];
  });
}

