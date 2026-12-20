#ifndef OSUI_JNI_H
#define OSUI_JNI_H

/*
 * Hand-written JNI declarations for the os-ui macOS native module.
 * These mirror the @native methods in osui.macos.JniBridge and are
 * implemented in AppKit Objective-C across the osui_<widget>.m files
 * (shared state and event dispatch in osui_core.m / osui_internal.h).
 */

#include <jni.h>

#ifdef __cplusplus
extern "C" {
#endif

/* ---- application lifecycle ---- */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nAppStart(JNIEnv *env, jobject thiz);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRunLoop(JNIEnv *env, jobject thiz);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAppStop(JNIEnv *env, jobject thiz);
/* Sets the application icon from the encoded image bytes (e.g. PNG); an empty
 * array clears it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAppSetIcon(JNIEnv *env, jobject thiz,
    jbyteArray bytes);

/* ---- disposal ---- */
/* Release every callback registration for `handle` and then release the native
 * object itself on the main queue. A zero handle is a no-op, which is what
 * makes a disposed component inert (osui_dispose.m). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDispose(JNIEnv *env, jobject thiz,
    jlong handle);

/* ---- window ---- */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nWindowCreate(JNIEnv *env, jobject thiz,
    jstring title, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowOpen(JNIEnv *env, jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowClose(JNIEnv *env, jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nWindowTitle(JNIEnv *env, jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowShow(JNIEnv *env, jobject thiz, jlong handle);

/* ---- window close callback ---- */
/* `callback` is an osui/macos/WindowCloseCallback; NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetCloseCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback);

/* ---- window panel-drop callback ---- */
/* The window's content view is the drop target for IDE surface drags: it registers
 * for the custom surface-drag type and reports the dropped payload's text from
 * performDragOperation:. `callback` is an osui/macos/WindowDropCallback; NULL
 * removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetDropCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback);
/* Register a callback for an IDE surface drag session ending outside a window.
 * `callback` is an osui/macos/SurfaceDragEndCallback; NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSurfaceDragEndSetCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback);
/* Drops `data` onto the window as if the user dropped an IDE surface on it,
 * routing the drop through the same callback the real drop reaches. For
 * tests. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateWindowDrop(JNIEnv *env, jobject thiz,
    jlong handle, jstring data, jint x, jint y);

/* ---- window geometry, z-order and activation ---- */
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Hide the window without destroying it (orderOut). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowHide(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWindowIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
/* Minimise into / restore from the Dock. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowMinimize(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowDeminiaturize(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWindowIsMinimized(JNIEnv *env,
    jobject thiz, jlong handle);
/* Zoom (maximise/restore toggle). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowMaximize(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWindowIsMaximized(JNIEnv *env,
    jobject thiz, jlong handle);
/* Z-order. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowRaise(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowLower(JNIEnv *env, jobject thiz,
    jlong handle);
/* Activation / focus. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowActivate(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWindowIsActive(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetFocusable(JNIEnv *env,
    jobject thiz, jlong handle, jboolean focusable);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWindowIsFocusable(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetFirstResponder(JNIEnv *env,
    jobject thiz, jlong handle, jlong view);

/* ---- window appearance ---- */
/* `appearance` is an osui.common.Appearance jniValue: 0=system, 1=light,
 * 2=dark. Setting one forces it on the window; 0 makes the window follow the
 * OS again. Getting one reports the forced appearance, or the OS appearance
 * the window resolves to when it follows the system. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWindowSetAppearance(JNIEnv *env,
    jobject thiz, jlong handle, jint appearance);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nWindowGetAppearance(JNIEnv *env,
    jobject thiz, jlong handle);

/* ---- button ---- */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nButtonCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring title, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nButtonGetTitle(JNIEnv *env, jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nButtonIsEnabled(JNIEnv *env, jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nButtonIsVisible(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* ---- check box ---- */
/* `state` is an osui.common.CheckState jniValue: 0=off, 1=on, 2=mixed. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nCheckBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring title, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nCheckBoxGetTitle(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetState(JNIEnv *env, jobject thiz,
    jlong handle, jint state);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nCheckBoxGetState(JNIEnv *env, jobject thiz,
    jlong handle);
/* Whether this control's toolkit can represent a mixed (tri-state) value. */
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCheckBoxSupportsMixedState(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCheckBoxIsEnabled(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCheckBoxIsVisible(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* ---- label (static text) ---- */
/* `alignment` is an osui.common.Alignment jniValue: 0=start, 1=center, 2=end. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nLabelCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h, jint alignment);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nLabelGetText(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nLabelIsEnabled(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nLabelIsVisible(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetAlignment(JNIEnv *env, jobject thiz,
    jlong handle, jint alignment);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nLabelGetAlignment(JNIEnv *env, jobject thiz,
    jlong handle);
/* `maxLines` of 1 is a single clipped line, 0 means unlimited. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nLabelSetMaxLines(JNIEnv *env, jobject thiz,
    jlong handle, jint maxLines);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nLabelGetMaxLines(JNIEnv *env, jobject thiz,
    jlong handle);

/* ---- text field (single-line editable input) ---- */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTextFieldCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nTextFieldGetText(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextFieldIsEnabled(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextFieldIsVisible(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
/* Greyed-out hint shown while the field is empty. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetPlaceholder(JNIEnv *env, jobject thiz,
    jlong handle, jstring placeholder);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nTextFieldGetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle);
/* Whether the field accepts typing (false for a read-only display field). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetEditable(JNIEnv *env, jobject thiz,
    jlong handle, jboolean editable);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextFieldIsEditable(JNIEnv *env, jobject thiz,
    jlong handle);
/* Replaces the field's contents and reports it as a user edit (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextFieldEdit(JNIEnv *env, jobject thiz,
    jlong handle, jstring text);

/* ---- password field (single-line secret input) ---- */
/* An NSSecureTextField: the same surface as the text field above, but every
 * character is rendered as a bullet. The handle is the field itself; its
 * text is still reported unmasked (masking is a rendering concern). */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nPasswordFieldCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nPasswordFieldGetText(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nPasswordFieldIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nPasswordFieldIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);
/* Greyed-out hint shown while the field is empty. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle, jstring placeholder);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nPasswordFieldGetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle);
/* Whether the field accepts typing (false for a read-only display field). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetEditable(JNIEnv *env,
    jobject thiz, jlong handle, jboolean editable);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nPasswordFieldIsEditable(JNIEnv *env,
    jobject thiz, jlong handle);
/* Replaces the field's contents and reports it as a user edit (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulatePasswordFieldEdit(JNIEnv *env,
    jobject thiz, jlong handle, jstring text);

/* ---- text area (multi-line editable input) ---- */
/* The handle is the NSTextView; the enclosing NSScrollView is tracked
 * natively alongside it and receives geometry/visibility changes. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTextAreaCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring text, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nTextAreaGetText(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextAreaIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextAreaIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
/* Whether the text may be edited (false for a read-only display area). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetEditable(JNIEnv *env, jobject thiz,
    jlong handle, jboolean editable);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTextAreaIsEditable(JNIEnv *env,
    jobject thiz, jlong handle);

/* ---- text area editing & highlighting ---- */
/* Writes {start, end} of the current selection into the 2-element jintArray
 * `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetSelection(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);
/* Moves the selection to [start, end), clamped to the document. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetSelection(JNIEnv *env,
    jobject thiz, jlong handle, jint start, jint end);
/* Inserts text at the caret, replacing the selection; fires the text-change
 * callback like any other edit. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaInsertText(JNIEnv *env,
    jobject thiz, jlong handle, jstring text);
/* Writes the caret's screen rectangle {x, y, width, height} into the
 * 4-element jintArray `out` (zeroes when the caret has no layout). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetCaretRect(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);
/* Applies display attributes to [from, from + length): `fg` (4 sRGB
 * components) is always applied; `bg` only when it holds 4 components with a
 * positive alpha; `bold` / `italic` derive the matching font traits from the
 * area's font. The text itself is untouched. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaHighlightRange(JNIEnv *env,
    jobject thiz, jlong handle, jint from, jint length, jdoubleArray fg,
    jdoubleArray bg, jboolean bold, jboolean italic);
/* Drops the display attributes (highlighting) from [from, from + length),
 * restoring the area's default drawing. Clamped to the document. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaClearHighlighting(JNIEnv *env,
    jobject thiz, jlong handle, jint from, jint length);

/* ---- text area surface palette ---- */
/* The area's own drawing colours: the document background and the default
 * text colour, each 4 sRGB components (red, green, blue, alpha). Setting the
 * foreground re-colours the whole document and the text typed from now on;
 * clearing a highlight restores the palette's foreground rather than the
 * toolkit's fixed default. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetBackground(JNIEnv *env,
    jobject thiz, jlong handle, jdouble red, jdouble green, jdouble blue,
    jdouble alpha);
/* Writes {red, green, blue, alpha} into the 4-element jdoubleArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetBackground(JNIEnv *env,
    jobject thiz, jlong handle, jdoubleArray out);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetForeground(JNIEnv *env,
    jobject thiz, jlong handle, jdouble red, jdouble green, jdouble blue,
    jdouble alpha);
/* Writes {red, green, blue, alpha} into the 4-element jdoubleArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaGetForeground(JNIEnv *env,
    jobject thiz, jlong handle, jdoubleArray out);

/* Associate `callback` (an osui/macos/KeyCallback) with a text area's native
 * handle. Shares the keyboard's registration table and dispatch. NULL removes
 * it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetKeyCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Press a key on a text area as if the user pressed it, routing the event
 * through the same callback the real key press reaches (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextAreaKeyDown(JNIEnv *env,
    jobject thiz, jlong handle, jstring key, jint keyCode, jint modifiers);
/* Release a key on a text area as if the user released it (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextAreaKeyUp(JNIEnv *env,
    jobject thiz, jlong handle, jstring key, jint keyCode, jint modifiers);

/* Replaces the area's contents and reports it as a user edit (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextAreaEdit(JNIEnv *env, jobject thiz,
    jlong handle, jstring text);
/* Inserts text through AppKit's real editing entry point, exercising the
 * NSTextViewDelegate hook (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTextAreaType(JNIEnv *env, jobject thiz,
    jlong handle, jstring text);

/* ---- events ---- */
/* Associate `callback` (an osui/macos/ActionCallback) with the native handle. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSetActionCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback);

/* Associate `callback` (an osui/macos/TextChangeCallback) with the native
 * handle so text edits route back to Scala. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextFieldSetTextChangeCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Associate `callback` (an osui/macos/TextChangeCallback) with a password
 * field's native handle. Shares the text field's registration table and
 * dispatch. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPasswordFieldSetTextChangeCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Associate `callback` (an osui/macos/TextChangeCallback) with a text area's
 * native handle. Shares the text field's registration table and dispatch.
 * NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTextAreaSetTextChangeCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Associate `callback` (an osui/macos/ToggleCallback) with the native handle.
 * NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCheckBoxSetStateChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* ---- test helpers ---- */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateClick(JNIEnv *env, jobject thiz,
    jlong handle);

/* Toggle a check box as if the user clicked it (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateToggle(JNIEnv *env, jobject thiz,
    jlong handle);

/* ---- radio button group ---- */
/* The group owns the AppKit action selector that keys its members' mutual
 * exclusivity. `parent` is a window handle; the group's members share the
 * window's content view as their superview. Returns 0 on failure. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nRadioGroupCreate(JNIEnv *env, jobject thiz,
    jlong parent);

/* ---- radio button ---- */
/* A radio button is created inside a group (`group` is a handle from
 * nRadioGroupCreate). Selection is On/Off only — there is no mixed state. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nRadioButtonCreate(JNIEnv *env, jobject thiz,
    jlong group, jstring title, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nRadioButtonGetTitle(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetSelected(JNIEnv *env, jobject thiz,
    jlong handle, jboolean selected);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRadioButtonIsSelected(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRadioButtonIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRadioButtonIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/ToggleCallback) with a radio button's
 * native handle. Shares the check box's registration table and contract: a
 * radio reports the same ToggleEvent. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRadioButtonSetStateChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Click a radio button through AppKit's real click path, so the group's
 * exclusivity and the callback dispatch are genuinely exercised (test
 * helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateRadioClick(JNIEnv *env, jobject thiz,
    jlong handle);

/* ---- combo box (drop-down list) ---- */
/* An NSComboBox. The selected index is tracked natively: AppKit exposes no
 * `selectedIndex` accessor, so the native delegate remembers it and fires the
 * selection event when the user picks an item. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nComboBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* `items` is a java.lang.String[]; replaces the whole list. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetItems(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray items);
/* Returns the current list as a java.lang.String[]. */
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nComboBoxGetItems(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nComboBoxGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle);
/* Whether the user may type an arbitrary value (vs. picking from the list). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetEditable(JNIEnv *env, jobject thiz,
    jlong handle, jboolean editable);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nComboBoxIsEditable(JNIEnv *env,
    jobject thiz, jlong handle);
/* The field's current value (the selected item, or typed text). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetText(JNIEnv *env, jobject thiz,
    jlong handle, jstring text);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nComboBoxGetText(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nComboBoxIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nComboBoxIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/SelectionCallback) with a combo box's
 * native handle. Shares the selection-dispatch contract: the combo box reports
 * the newly selected index. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nComboBoxSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Select an item as if the user picked it from the drop-down, routing the
 * change through the real delegate/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateComboBoxSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index);

/* ---- list box (single-column NSTableView) ---- */
/* The handle is the NSTableView; geometry and visibility live on the
 * enclosing NSScrollView, which the native layer owns. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nListBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* `items` is a java.lang.String[]; replaces the whole list and clears the
 * selection. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetItems(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray items);
/* Returns the current list as a java.lang.String[]. */
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nListBoxGetItems(JNIEnv *env,
    jobject thiz, jlong handle);
/* An out-of-range index is ignored; a list box cannot be deselected. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nListBoxGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nListBoxIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nListBoxIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/SelectionCallback) with a list box's
 * native handle. Shares the selection-dispatch contract with the combo box:
 * the list box reports the newly selected index. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nListBoxSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Select an item as if the user picked it from the list, routing the change
 * through the real delegate/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateListBoxSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index);

/* ---- tab strip (NSTabView) ---- */
/* The handle is the NSTabView; it is attached directly (it IS the strip), so
 * geometry and visibility apply to it itself. An NSTabView is an NSView, not an
 * NSControl, so it has no native disabled state of its own — the enabled flag is
 * remembered on the native target and round-tripped. `tabs` is a
 * java.lang.String[]; replacing it rebuilds the strip and selects the first tab
 * (a tab strip always shows exactly one tab; an empty list selects nothing). */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTabStripCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* Show a custom, left-aligned tab row with a close icon on each tab. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetClosable(JNIEnv *env, jobject thiz,
    jlong handle, jboolean closable);
/* Set/read the tab labels' vertical placement: 0=top, 1=center, 2=bottom. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetVerticalAlignment(JNIEnv *env,
    jobject thiz, jlong handle, jint alignment);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nTabStripGetVerticalAlignment(JNIEnv *env,
    jobject thiz, jlong handle);
/* Set/read the tab header's background and foreground sRGB components. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetPalette(JNIEnv *env, jobject thiz,
    jlong handle, jdoubleArray background, jdoubleArray foreground);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripGetPalette(JNIEnv *env, jobject thiz,
    jlong handle, jdoubleArray out);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetTabs(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray tabs);
/* Set one draggable payload per tab; empty payloads disable that tab's drag. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetDragPayloads(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray payloads);
/* Returns the current tab list as a java.lang.String[]. */
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nTabStripGetTabs(JNIEnv *env,
    jobject thiz, jlong handle);
/* An out-of-range index is ignored; a tab strip always shows one tab, so it
 * cannot be deselected either. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index);
/* Returns the selected tab's index, or -1 when there are no tabs. */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nTabStripGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTabStripIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTabStripIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/SelectionCallback) with a tab strip's
 * native handle. Shares the combo box / list box selection-dispatch contract:
 * the tab strip reports the newly selected tab. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTabStripSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Select a tab as if the user picked it from the strip, routing the change
 * through the real delegate/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTabStripSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index);
/* Test whether a local point is routed to the tab view by window hit-testing. */
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTabStripHitTestIsSelf(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y);
/* Simulate a mouse-down on an item at a local y coordinate (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTabStripMouseDown(JNIEnv *env,
    jobject thiz, jlong handle, jint index, jint y);
/* Simulate clicking a tab's close icon (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTabStripClose(JNIEnv *env,
    jobject thiz, jlong handle, jint index);

/* ---- table / grid (multi-column NSTableView) ---- */
/* The handle is the NSTableView; geometry and visibility live on the
 * enclosing NSScrollView, which the native layer owns. The table starts
 * with no columns: the headers and the grid are replaced right after
 * creation, which is also how a later change arrives. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTableCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* `columns` is a java.lang.String[] of header titles; replaces the headers
 * (the selection stays — the rows are untouched). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetColumns(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray columns);
/* Returns the current headers as a java.lang.String[]. */
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nTableGetColumns(JNIEnv *env,
    jobject thiz, jlong handle);
/* `rows` is a java.lang.String[][] — one java.lang.String[] of cell values
 * per row (rows may be ragged); replaces the whole grid and clears the
 * selection. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetRows(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray rows);
/* Returns the current grid as a java.lang.String[][]. */
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nTableGetRows(JNIEnv *env,
    jobject thiz, jlong handle);
/* An out-of-range index is ignored; a table cannot be deselected. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nTableGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTableIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTableIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/SelectionCallback) with a table's
 * native handle. Shares the selection-dispatch contract with the combo box:
 * the table reports the newly selected row. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTableSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Select a row as if the user picked it from the grid, routing the change
 * through the real delegate/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTableSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index);

/* ---- tree view (hierarchical NSOutlineView) ---- */
/* The handle is the NSOutlineView; geometry and visibility live on the
 * enclosing NSScrollView, which the native layer owns. The tree is a flat
 * list of nodes — each with a label and the flat index of its parent (-1 for
 * a root) — rendered as a hierarchy with disclosure triangles. `nTreeSetNodes`
 * replaces the whole tree (collapsing every node and clearing the selection),
 * which is also how the initial data arrives right after creation. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTreeCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* Set/read the tree labels' vertical placement: 0=top, 1=center, 2=bottom. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetVerticalAlignment(JNIEnv *env,
    jobject thiz, jlong handle, jint alignment);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nTreeGetVerticalAlignment(JNIEnv *env,
    jobject thiz, jlong handle);
/* `labels`, `parents` and `icons` are parallel java.lang arrays — one label,
 * one parent index and one system-symbol icon per node ("" for no icon);
 * replaces the whole tree and clears the selection. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetNodes(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray labels, jintArray parents, jobjectArray icons);
/* Returns the current node labels as a java.lang.String[]. */
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nTreeGetLabels(JNIEnv *env,
    jobject thiz, jlong handle);
/* Returns the current parent indices as a int[]. */
JNIEXPORT jintArray JNICALL Java_osui_macos_JniBridge_nTreeGetParents(JNIEnv *env,
    jobject thiz, jlong handle);
/* Returns the current system-symbol icon names as a java.lang.String[]. */
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nTreeGetIcons(JNIEnv *env,
    jobject thiz, jlong handle);
/* Whether the node at `index` is expanded (its children are visible). */
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTreeIsExpanded(JNIEnv *env,
    jobject thiz, jlong handle, jint index);
/* Expand / collapse the node at `index`; an out-of-range index is ignored. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetExpanded(JNIEnv *env, jobject thiz,
    jlong handle, jint index, jboolean expanded);
/* An out-of-range index is ignored; a tree cannot be deselected. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nTreeGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTreeIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTreeIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/SelectionCallback) with a tree's
 * native handle. Shares the selection-dispatch contract with the combo box /
 * list box / table: the tree reports the newly selected node. NULL removes
 * it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Select a node as if the user picked it from the tree, routing the change
 * through the real delegate/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTreeSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index);

/* Associate `callback` (an osui/macos/ActivationCallback) with a tree's native
 * handle: the tree reports item activations (a double-click on a node) through
 * it. NULL removes a previous registration. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTreeSetActivatedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Activate a node as if the user double-clicked it, routing the activation
 * through the real mouse path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateTreeActivate(JNIEnv *env, jobject thiz,
    jlong handle, jint index);

/* ---- outline / expandable list (columnar NSBrowser) ---- */
/* The handle is the NSBrowser; geometry and visibility live on the enclosing
 * scroll view, which the native layer owns. The browser is the tree's flat
 * node model rendered as a columnar hierarchy — selecting a node reveals its
 * children in the next column. `nBrowserSetNodes` replaces the whole tree
 * (reloading the browser and clearing the selection), which is also how the
 * initial data arrives right after creation. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nBrowserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* `labels` and `parents` are parallel java.lang arrays — one label and one
 * parent index per node; replaces the whole tree and clears the selection. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetNodes(JNIEnv *env, jobject thiz,
    jlong handle, jobjectArray labels, jintArray parents);
/* Returns the current node labels as a java.lang.String[]. */
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nBrowserGetLabels(JNIEnv *env,
    jobject thiz, jlong handle);
/* Returns the current parent indices as a int[]. */
JNIEXPORT jintArray JNICALL Java_osui_macos_JniBridge_nBrowserGetParents(JNIEnv *env,
    jobject thiz, jlong handle);
/* Selects the node at `index`, revealing its ancestors; an out-of-range index
 * is ignored and a programmatic write stays silent. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index);
/* The flat index of the node currently selected (the deepest selection), or
 * -1 when nothing is selected. */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nBrowserGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nBrowserIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nBrowserIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/SelectionCallback) with a browser's
 * native handle. Shares the selection-dispatch contract with the combo box /
 * list box / table / tree: the browser reports the newly selected node. NULL
 * removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBrowserSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Select a node as if the user picked it from the browser, routing the change
 * through the real selection path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateBrowserSelect(JNIEnv *env, jobject thiz,
    jlong handle, jint index);

/* ---- image / icon view (NSImageView) ---- */
/* The handle is the NSImageView; it is attached directly (it scales its image
 * rather than scrolling), so geometry and visibility apply to it itself. The
 * value is the image's BYTES: the original encoded data is kept so `image`
 * round-trips exactly, and the view reports a click through the shared click
 * dispatch the button and search field already use (nSetActionCallback /
 * nSimulateClick — no new dispatch is introduced here). */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nImageViewCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* `bytes` is the encoded image data (e.g. PNG); an empty array clears the
 * image. The original bytes are kept so `nImageViewGetImage` echoes them back. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nImageViewSetImage(JNIEnv *env, jobject thiz,
    jlong handle, jbyteArray bytes);
/* Returns the image's current bytes (an empty array when no image is set). */
JNIEXPORT jbyteArray JNICALL Java_osui_macos_JniBridge_nImageViewGetImage(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nImageViewSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nImageViewIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nImageViewSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nImageViewIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nImageViewSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nImageViewGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* ---- canvas (custom drawing surface) ---- */
/* The handle is a self-painting NSControl; it is attached directly (it IS the
 * drawing surface, not a scrolling widget), so geometry and visibility apply
 * to it itself. The value is the drawing commands' ENCODED form: the encoded
 * bytes are kept verbatim so `commands` round-trips exactly, and the Scala
 * layer owns the codec. A canvas carries no events of its own — it is a pure
 * display surface — so no callback machinery is introduced here. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nCanvasCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* `bytes` is the encoded command stream (the Scala codec's output); an empty
 * array clears the drawing. The original bytes are kept so
 * `nCanvasGetCommands` echoes them back, and a write schedules a repaint. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCanvasSetCommands(JNIEnv *env, jobject thiz,
    jlong handle, jbyteArray bytes);
/* Returns the commands' current bytes (an empty array when nothing is set). */
JNIEXPORT jbyteArray JNICALL Java_osui_macos_JniBridge_nCanvasGetCommands(JNIEnv *env,
    jobject thiz, jlong handle);
/* Test helper: force one synchronous paint (drawRect: called directly —
 * AppKit's deferred display never runs without a run loop) and return the
 * cumulative paint count. */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nCanvasForceRender(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCanvasSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCanvasIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCanvasSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCanvasIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCanvasSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCanvasGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* ---- web view (WKWebView) ---- */
/* The handle is a WKWebView; it is attached directly (it IS the page surface,
 * not a scrolling widget), so geometry and visibility apply to it itself. The
 * value is the page's HTML, kept verbatim so `html` round-trips exactly;
 * writing it also tells WebKit to load the page (fire-and-forget). A web view
 * carries no events of its own here — the page-load completion is an
 * asynchronous, run-loop-driven notification that this bridge's synchronous,
 * run-loop-free test model deliberately leaves out. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nWebViewCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* `html` is the page's HTML; an empty string clears the page. The original
 * string is kept so `nWebViewGetHtml` echoes it back. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWebViewSetHtml(JNIEnv *env, jobject thiz,
    jlong handle, jstring html);
/* Returns the page's current HTML (an empty string when nothing is set). */
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nWebViewGetHtml(JNIEnv *env, jobject thiz,
    jlong handle);
/* A WKWebView has no native disabled state of its own; the enabled flag is
 * carried on the view and round-tripped (it has no rendering or interaction
 * effect). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWebViewSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWebViewIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWebViewSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nWebViewIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWebViewSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nWebViewGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* ---- slider (NSSlider) ---- */
/* The range, value, orientation and tick marks all round-trip on the control
 * itself; `value` clamps an out-of-range write to the range. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSliderCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetMinValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble min);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSliderGetMinValue(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetMaxValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble max);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSliderGetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle);
/* An out-of-range value is clamped to the range, not ignored. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSliderGetValue(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetVertical(JNIEnv *env, jobject thiz,
    jlong handle, jboolean vertical);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSliderIsVertical(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetNumberOfTickMarks(JNIEnv *env,
    jobject thiz, jlong handle, jint count);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nSliderGetNumberOfTickMarks(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSliderIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSliderIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/ValueCallback) with a slider's native
 * handle. The slider reports both the value it replaced and the new one.
 * NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSliderSetValueChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Move the knob to `value` as if the user dragged it there, routing the change
 * through the real action/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSliderChange(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value);

/* ---- progress bar (NSProgressIndicator) ---- */
/* The bar is display-only and fires no events. A freshly created bar is
 * determinate; `value` clamps an out-of-range write to the range. Setting
 * `indeterminate` also starts/stops the native indeterminate animation.
 * `enabled` is remembered intent: the control has no native disabled state. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nProgressBarCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetMinValue(JNIEnv *env,
    jobject thiz, jlong handle, jdouble min);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nProgressBarGetMinValue(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle, jdouble max);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nProgressBarGetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle);
/* An out-of-range value is clamped to the range, not ignored. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nProgressBarGetValue(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetIndeterminate(JNIEnv *env,
    jobject thiz, jlong handle, jboolean indeterminate);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nProgressBarIsIndeterminate(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nProgressBarIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nProgressBarIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nProgressBarGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);

/* ---- spin box / numeric stepper (NSStepper) ---- */
/* The range, step and value all round-trip on the control; `value` clamps an
 * out-of-range write to the range. The stepper reports value changes through
 * its target/action mechanism, like the slider. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSpinBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetMinValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble min);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetMinValue(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetMaxValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble max);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetMaxValue(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetIncrement(JNIEnv *env, jobject thiz,
    jlong handle, jdouble increment);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetIncrement(JNIEnv *env,
    jobject thiz, jlong handle);
/* An out-of-range value is clamped to the range, not ignored. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jdouble value);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nSpinBoxGetValue(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSpinBoxIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSpinBoxIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/ValueCallback) with a spin box's native
 * handle. Shares the slider's value-change dispatch: the spin box reports both
 * the value it replaced and the new one. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSpinBoxSetValueChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Step the value to `value` as if the user stepped it there, routing the change
 * through the real action/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSpinBoxChange(JNIEnv *env,
    jobject thiz, jlong handle, jdouble value);

/* ---- date picker (NSDatePicker) ---- */
/* The picked instant is carried as epoch milliseconds and round-trips exactly;
 * the control holds whatever instant it is given. The picker reports changes
 * through its target/action mechanism, like the slider. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nDatePickerCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetValue(JNIEnv *env, jobject thiz,
    jlong handle, jlong millis);
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nDatePickerGetValue(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nDatePickerIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nDatePickerIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/DateCallback) with a date picker's
 * native handle. The picker reports both the instant it replaced and the new
 * one, as epoch milliseconds. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDatePickerSetValueChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Pick `millis` as if the user chose it, routing the change through the real
 * action/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateDatePickerChange(JNIEnv *env,
    jobject thiz, jlong handle, jlong millis);

/* ---- colour well (NSColorWell) ---- */
/* The colour is carried as its sRGB components (red, green, blue, alpha), each
 * in the 0.0-1.0 range; they round-trip exactly. The well reports colour
 * changes through its target/action mechanism, like the slider. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nColorWellCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* Writes {red, green, blue, alpha} into the supplied 4-element jdoubleArray. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellSetColor(JNIEnv *env, jobject thiz,
    jlong handle, jdouble red, jdouble green, jdouble blue, jdouble alpha);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellGetColor(JNIEnv *env, jobject thiz,
    jlong handle, jdoubleArray out);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nColorWellIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nColorWellIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/ColorCallback) with a colour well's
 * native handle. Each callback argument is a 4-element jdoubleArray of sRGB
 * components (red, green, blue, alpha). NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nColorWellSetColorChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Change the colour as if the user picked it, routing the change through the
 * real action/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateColorWellChange(JNIEnv *env,
    jobject thiz, jlong handle, jdouble red, jdouble green, jdouble blue, jdouble alpha);

/* ---- font chooser (font panel + a button that shows the font) ---- */
/* The font is carried as its family (a string) and point size (a double). The
 * chooser opens the toolkit's font panel; a change arrives through the
 * target/action path, like the other controls. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFontChooserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetFamily(JNIEnv *env, jobject thiz,
    jlong handle, jstring family);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nFontChooserGetFamily(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetFontSize(JNIEnv *env,
    jobject thiz, jlong handle, jdouble size);
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nFontChooserGetFontSize(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFontChooserIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFontChooserIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/FontCallback) with a font chooser's
 * native handle. The callback reports both the font it replaced and the new
 * one, as a family string and a point size. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserSetFontChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Open the toolkit's font chooser so the user can pick a font. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFontChooserShowChooser(JNIEnv *env,
    jobject thiz, jlong handle);

/* Change the font as if the user picked it, routing the change through the
 * real action/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateFontChooserChange(JNIEnv *env,
    jobject thiz, jlong handle, jstring family, jdouble size);

/* ---- file chooser (open/save panels) ---- */
/* The chooser holds the path of the file that was picked (the empty string
 * when nothing has been picked). A pick arrives through the target/action
 * path, like the other controls. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFileChooserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* The folder chooser: the same control, but its panel picks directories instead
 * of files. Everything else is shared with the file chooser. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFolderChooserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* The save chooser: the same control, but its panel is a save panel. Everything
 * else is shared with the file chooser. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSaveChooserCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetPath(JNIEnv *env, jobject thiz,
    jlong handle, jstring path);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nFileChooserGetPath(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFileChooserIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFileChooserIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/FileCallback) with a file chooser's
 * native handle. The callback reports the path of the file that was picked.
 * NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserSetFileChosenCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Open the toolkit's file chooser so the user can pick a file. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFileChooserShowChooser(JNIEnv *env,
    jobject thiz, jlong handle);

/* Pick `path` as if the user chose it, routing the change through the real
 * action/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateFileChooserChange(JNIEnv *env,
    jobject thiz, jlong handle, jstring path);

/* ---- dialog windows (modal / modeless) ---- */
/* A dialog is a top-level window shown modelessly (nDialogOpen) or modally
 * (nDialogExec), and dismissed with a result code (nDialogDismiss). The handle
 * is the dialog's window; the dismissal arrives through the target/action path,
 * like the other controls. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nDialogCreate(JNIEnv *env, jobject thiz,
    jstring title, jint x, jint y, jint w, jint h);
/* Show the dialog modelessly and return (orderFront, made key). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogOpen(JNIEnv *env, jobject thiz,
    jlong handle);
/* Run the dialog modally; blocks until dismissed and returns the code the
 * dismissal reported. */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nDialogExec(JNIEnv *env, jobject thiz,
    jlong handle);
/* Dismiss the dialog with `code`, hiding it and firing the dismiss callback. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogDismiss(JNIEnv *env, jobject thiz,
    jlong handle, jint code);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nDialogTitle(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nDialogIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
/* Show / hide the dialog without dismissing it (orderFront / orderOut). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/DialogCallback) with a dialog's native
 * handle. The callback reports the dismissal code. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nDialogSetDismissCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Dismiss `code` as if the dialog had been dismissed, routing the dismissal
 * through the same callback the real dismissal reaches (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateDialogDismiss(JNIEnv *env,
    jobject thiz, jlong handle, jint code);

/* ---- alert / message box (NSAlert) ---- */
/* An alert is a message box: a message, an optional informative sub-line and a
 * row of buttons, shown modally. The handle is the NSAlert; exec returns the
 * clicked button's index (0-based, in the order the buttons were added). */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nAlertCreate(JNIEnv *env, jobject thiz,
    jstring message, jstring informativeText, jobjectArray buttons);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nAlertGetMessage(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAlertSetMessage(JNIEnv *env, jobject thiz,
    jlong handle, jstring message);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nAlertGetInformativeText(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAlertSetInformativeText(JNIEnv *env,
    jobject thiz, jlong handle, jstring text);
/* The button titles, in the order they were added. */
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nAlertGetButtons(JNIEnv *env,
    jobject thiz, jlong handle);
/* Run the alert modally; blocks until a button is clicked and returns that
 * button's index (0-based). */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nAlertExec(JNIEnv *env, jobject thiz,
    jlong handle);

/* Associate `callback` (an osui/macos/AlertCallback) with an alert's native
 * handle. The callback reports the clicked button's index. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAlertSetButtonCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Click `index` as if the user had clicked it, routing the click through the
 * same callback the real click reaches (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateAlertButton(JNIEnv *env,
    jobject thiz, jlong handle, jint index);

/* ---- menu bar (application menu) ---- */
/* On macOS the menu bar is application-global: nMenuBarCreate builds an NSMenu
 * and installs it as NSApp.mainMenu, the one bar every window shares. The
 * handle is the bar's NSMenu. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuBarCreate(JNIEnv *env, jobject thiz);
/* Appends a top-level menu named `title` to the bar and returns its handle:
 * the new NSMenuItem, which carries an initially empty submenu for the menu
 * items a later step will add. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuBarAddMenu(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
/* Removes a top-level menu from the bar; a menu the bar does not hold is
 * left alone. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuBarRemoveMenu(JNIEnv *env, jobject thiz,
    jlong handle, jlong menu);
/* The number of top-level menus the bar currently holds. */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nMenuBarGetMenuCount(JNIEnv *env,
    jobject thiz, jlong handle);
/* A top-level menu's title. */
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nMenuGetTitle(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
/* Sets the title of a top-level menu's submenu — the label the bar renders
 * for the application menu. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuSetSubmenuTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);

/* ---- menu items ---- */
/* The dropdown of a top-level menu is the submenu of its NSMenuItem: each add
 * function appends a new NSMenuItem to that submenu and returns the item's
 * handle. */
/* Appends a plain menu item named `title`. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuAddItem(JNIEnv *env, jobject thiz,
    jlong menu, jstring title);
/* Appends a separator line. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuAddSeparator(JNIEnv *env, jobject thiz,
    jlong menu);
/* Appends a tickable check item named `title` with the given initial state. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuAddCheckItem(JNIEnv *env, jobject thiz,
    jlong menu, jstring title, jboolean checked);
/* Appends a radio item named `title` with the given initial selection; the
 * group's exclusivity is enforced on the Scala side. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuAddRadioItem(JNIEnv *env, jobject thiz,
    jlong menu, jstring title, jboolean selected);
/* Removes an item from the menu's submenu; an item the menu does not hold is
 * left alone. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuRemoveItem(JNIEnv *env, jobject thiz,
    jlong menu, jlong item);
/* The number of items the menu's submenu currently holds. */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nMenuGetItemCount(JNIEnv *env, jobject thiz,
    jlong menu);
/* A menu item's title. */
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nMenuItemGetTitle(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuItemSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
/* A check / radio item's tick state. */
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nMenuItemGetChecked(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuItemSetChecked(JNIEnv *env, jobject thiz,
    jlong handle, jboolean checked);
/* Associate `callback` (an osui/macos/ToggleCallback) with a check / radio menu
 * item. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuItemSetStateChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);
/* Toggle a check menu item as if the user clicked it (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMenuToggle(JNIEnv *env, jobject thiz,
    jlong handle);
/* Select a radio menu item as if the user clicked it (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMenuSelect(JNIEnv *env, jobject thiz,
    jlong handle);

/* ---- submenus ---- */
/* A submenu is a menu item carrying its own submenu, appended to the parent
 * menu's dropdown; the returned handle is that item, which the menu and menu
 * item functions above serve unchanged (they operate on the carrier's
 * submenu). A submenu lives for the lifetime of the menu bar. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMenuAddSubmenu(JNIEnv *env, jobject thiz,
    jlong menu, jstring title);

/* ---- standard menu item actions & key equivalents ---- */
/* A standard action item carries no action target of its own: its action is
 * one of AppKit's responder-chain editing selectors, routed to the window's
 * first responder, which also decides the item's enabled state. Recognized
 * names: "undo", "redo", "cut", "copy", "paste", "selectAll"; an unrecognized
 * name leaves the item unchanged. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuItemSetStandardAction(JNIEnv *env,
    jobject thiz, jlong handle, jstring action);
/* The item's standard action name, or "" when it carries none (test helper). */
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nMenuItemGetActionName(JNIEnv *env,
    jobject thiz, jlong handle);
/* Sets the item's keyboard shortcut: the characters typed with the modifiers
 * held (an osui.common.KeyModifiers bitmask). An empty `chars` removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMenuItemSetKeyEquivalent(JNIEnv *env,
    jobject thiz, jlong handle, jstring chars, jint modifiers);

/* ---- view reparent ---- */
/* Move a widget to another container or window after creation: detach it from
 * its current superview and re-attach it under the new parent (a window's
 * content view or another view). Scala-side child bookkeeping of the old and
 * new parents is the caller's concern. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nViewReparent(JNIEnv *env, jobject thiz,
    jlong view, jlong parent);

/* ---- view autoresizing ---- */
/* Set the autoresizing mask that decides how the widget's view follows its
 * superview's resize — the NSViewAutoresizingMask bits (a bit set makes that
 * margin or dimension flexible, a bit unset keeps it fixed). The mask is
 * applied to the view the parent actually holds: for a widget whose handle is
 * an inner view (a text area's text view), the walk climbs past the clip and
 * scroll views to the outermost view of the chain. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nViewSetAutoresizingMask(JNIEnv *env, jobject thiz,
    jlong handle, jint mask);

/* ---- context menu (pop-up menu) ---- */
/* A context menu is the same shape as a menu-bar menu — an NSMenuItem carrying
 * a submenu — but it is installed in no bar: it pops up where the user asks for
 * it. The menu item functions above serve it unchanged (they operate on the
 * carrier's submenu); the functions here are the only context-menu-specific
 * surface. */
/* Create a context menu — an NSMenuItem carrying an empty submenu, installed
 * in no bar — and return its handle. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nContextMenuCreate(JNIEnv *env, jobject thiz);
/* Attach the menu to the widget's view — the right-click hook: a right-click
 * (control-click) on the view pops the menu up. A `menu` of 0 detaches. A
 * widget whose handle is not a view (an alert) has no view to carry a menu, so
 * attaching to it is a no-op. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nContextMenuAttach(JNIEnv *env, jobject thiz,
    jlong handle, jlong menu);
/* Whether a context menu is currently attached to the widget's view. */
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nContextMenuIsAttached(JNIEnv *env,
    jobject thiz, jlong handle);
/* Pop the menu up at the point (`x`, `y`) — relative to the view the menu is
 * attached to when it is attached, in screen coordinates when it is not — and
 * block until it is dismissed. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nContextMenuPopUp(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y);

/* ---- toggle / switch button (NSSwitch) ---- */
/* A switch button is a check box in all but appearance: the same on/off state
 * and the same toggle event, rendered as a sliding switch. It carries no title
 * and has no true mixed state: the SDK keeps a Mixed write as-is, but the
 * control can only represent Off/On, so a Mixed write is settled as On.
 * `state` is an osui.common.CheckState jniValue: 0=off, 1=on. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSwitchButtonCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetState(JNIEnv *env, jobject thiz,
    jlong handle, jint state);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nSwitchButtonGetState(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSwitchButtonIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSwitchButtonIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/ToggleCallback) with a switch button's
 * native handle. Shares the check box's toggle-dispatch contract: the switch
 * reports the same ToggleEvent. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSwitchButtonSetStateChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Toggle the switch as if the user clicked it, routing the change through the
 * real action/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSwitchButtonToggle(JNIEnv *env,
    jobject thiz, jlong handle);

/* ---- segmented control (NSSegmentedControl) ---- */
/* A row of labelled segments of which the user picks exactly one. Selection is
 * reported through the same SelectionCallback contract as the combo box / list
 * box. A fresh control selects nothing (-1); an out-of-range index is ignored
 * (AppKit throws NSRangeException on an out-of-range setSelectedSegment:, so
 * the bridge bounds-checks). */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSegmentedControlCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetSegments(JNIEnv *env,
    jobject thiz, jlong handle, jobjectArray segments);
JNIEXPORT jobjectArray JNICALL Java_osui_macos_JniBridge_nSegmentedControlGetSegments(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nSegmentedControlGetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetSelectedIndex(JNIEnv *env,
    jobject thiz, jlong handle, jint index);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSegmentedControlIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSegmentedControlIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/SelectionCallback) with a segmented
 * control's native handle. Shares the combo box / list box selection-dispatch
 * contract. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSegmentedControlSetSelectionChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Select a segment as if the user picked it, routing the change through the
 * real action/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSegmentedControlSelect(JNIEnv *env,
    jobject thiz, jlong handle, jint index);

/* ---- rating / star control (composite: a row of star buttons) ---- */
/* AppKit has no dedicated rating control, so the bridge builds one from a row
 * of star buttons in a container view. The rating is an Int (0 = unrated,
 * 1..maxRating = that many stars lit); an out-of-range write is clamped into
 * 0..maxRating. `maxRating` is fixed at creation. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nRatingControlCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h, jint maxRating);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nRatingControlGetRating(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetRating(JNIEnv *env,
    jobject thiz, jlong handle, jint rating);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRatingControlIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nRatingControlIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/RatingCallback) with a rating control's
 * native handle. NULL removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRatingControlSetRatingChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Rate `rating` stars as if the user clicked that star, routing the change
 * through the real action/callback path (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateRatingControlChange(JNIEnv *env,
    jobject thiz, jlong handle, jint rating);

/* ---- search field (NSSearchField) ---- */
/* A search field is a text field whose distinctive behaviour is the submit:
 * the user types a query and submits it (presses Return). It reuses the text
 * field's text-change machinery and the button's action machinery for the
 * submit. A fresh field starts empty. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSearchFieldCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nSearchFieldGetText(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetText(JNIEnv *env,
    jobject thiz, jlong handle, jstring text);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nSearchFieldGetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetPlaceholder(JNIEnv *env,
    jobject thiz, jlong handle, jstring placeholder);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSearchFieldIsEditable(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetEditable(JNIEnv *env,
    jobject thiz, jlong handle, jboolean editable);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSearchFieldIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSearchFieldIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);

/* Associate `callback` (an osui/macos/TextChangeCallback) with a search field's
 * native handle. Shares the text field's text-change-dispatch contract. NULL
 * removes it. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSearchFieldSetTextChangeCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* Replace the field's contents and report it as a user edit, routing the change
 * through the same callback the real typing path reaches (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSearchFieldEdit(JNIEnv *env,
    jobject thiz, jlong handle, jstring text);

/* Submit the field as if the user pressed Return, routing the activation
 * through the same action callback the real submit reaches (test helper). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSearchFieldSearch(JNIEnv *env,
    jobject thiz, jlong handle);

/* ---- panel (container) ---- */
/* A panel is a plain container: an NSBox placed inside a window (or another
 * container) that adopts child widgets as subviews. It fires no events of its
 * own. The handle is the NSBox. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nPanelCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPanelSetBackground(JNIEnv *env, jobject thiz,
    jlong handle, jdouble red, jdouble green, jdouble blue, jdouble alpha);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPanelSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nPanelIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPanelSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nPanelIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPanelSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nPanelGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* ---- group box (titled container) ---- */
/* A group box is a panel in all but appearance: the same NSBox, but its border
 * carries a title. Only creation and the title differ from the panel; the
 * enabled/visibility/bounds operations are the same. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nGroupBoxCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGroupBoxSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nGroupBoxGetTitle(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGroupBoxSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nGroupBoxIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGroupBoxSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nGroupBoxIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGroupBoxSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGroupBoxGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* ---- stack / card layout (NSStackView) ---- */
/* A stack is a container that shows exactly one of its children (a card) at a
 * time. The handle is the NSStackView. `enabled` is the user intent remembered
 * natively (the NSStackView is an NSView, not an NSControl). The selected
 * index is tracked natively; an out-of-range write is ignored. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nStackCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* Parents `card` into the stack as a hidden card; a no-op if it is already one. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackAddCard(JNIEnv *env, jobject thiz,
    jlong handle, jlong card);
/* Detaches `card` from the stack, re-syncing the remembered selection. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackRemoveCard(JNIEnv *env, jobject thiz,
    jlong handle, jlong card);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nStackGetSelectedIndex(JNIEnv *env, jobject thiz,
    jlong handle);
/* An out-of-range index is ignored. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetSelectedIndex(JNIEnv *env, jobject thiz,
    jlong handle, jint index);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nStackIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nStackIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStackGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* ---- flow layout container ---- */
/* A flow lays its children out in rows, wrapping a child that no longer fits
 * the container's width onto a new row beneath it. Every child keeps its own
 * size; the container only positions the children. The handle is the custom
 * NSView subclass. `enabled` is the user intent remembered natively (the view
 * is an NSView, not an NSControl). It fires no events of its own. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFlowCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetSpacing(JNIEnv *env, jobject thiz,
    jlong handle, jint spacing);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nFlowGetSpacing(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFlowIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFlowIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
/* Parents `child` into the flow and re-lays it out; a no-op if it is already
 * a child. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);
/* Detaches `child` from the flow and re-lays it out. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFlowRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);

/* ---- grid layout container ---- */
/* A grid arranges its children in a fixed number of columns, row by row; the
 * cells are uniform (as large as the largest child) and every child keeps its
 * own size, placed at the top-left of its cell. The handle is the custom NSView
 * subclass. `enabled` is the user intent remembered natively (the view is an
 * NSView, not an NSControl). It fires no events of its own. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nGridCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* A value outside 1..Integer.MAX_VALUE is clamped to at least 1. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridSetColumns(JNIEnv *env, jobject thiz,
    jlong handle, jint columns);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nGridGetColumns(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridSetSpacing(JNIEnv *env, jobject thiz,
    jlong handle, jint spacing);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nGridGetSpacing(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nGridIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nGridIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
/* Parents `child` into the grid and re-lays it out; a no-op if it is already
 * a child. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);
/* Detaches `child` from the grid and re-lays it out. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nGridRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);

/* ---- border layout container ---- */
/* A border places its children into five named regions around the edges of the
 * container (north / south / east / west / centre). Each region holds at most
 * one child; adding to an occupied region replaces the one already there. The
 * regions size themselves around the children they hold. The handle is the
 * custom NSView subclass. `enabled` is the user intent remembered natively (the
 * view is an NSView, not an NSControl). It fires no events of its own. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nBorderCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderSetSpacing(JNIEnv *env, jobject thiz,
    jlong handle, jint spacing);
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nBorderGetSpacing(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nBorderIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nBorderIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
/* Parents `child` into `region` and re-lays it out; a no-op if it is already a
 * child of that region. `region` is an osui.common.BorderRegion jniValue. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child, jint region);
/* Detaches `child` from the border and re-lays it out. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nBorderRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);

/* ---- scrollable content container ---- */
/* A scroller is a container whose content scrolls when it outgrows the visible
 * area: an NSScrollView whose document view is the content. It holds at most
 * one piece of content (adding a second replaces the one already there), and
 * the content keeps its own size — the size of the scrollable area. The handle
 * is the scroll view. `enabled` is the user intent remembered natively (the
 * scroll view is an NSView, not an NSControl). It fires no events of its own. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nScrollerCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nScrollerIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nScrollerIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
/* Adopts `child` as the scroller's content, replacing any content it already
 * holds. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);
/* Detaches the scroller's content, if it is `child`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScrollerRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);

/* ---- collapsible / disclosure section ---- */
/* A section is a container whose children are shown when the section is
 * expanded and hidden when it is collapsed: a header NSButton (a disclosure
 * chevron beside the title) on top of a plain NSView that adopts the children.
 * Clicking the header flips the state and fires the toggle event the check box
 * / switch / radio share (expanded = On, collapsed = Off). The handle is the
 * section view. `enabled` is the user intent remembered natively (the view is
 * an NSView, not an NSControl); it is applied to the header so a disabled
 * section cannot be clicked. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSectionCreate(JNIEnv *env, jobject thiz,
    jlong parent, jstring title, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetTitle(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
/* Reads back the title shown in the disclosure header. */
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nSectionGetTitle(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetExpanded(JNIEnv *env, jobject thiz,
    jlong handle, jboolean expanded);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSectionIsExpanded(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSectionIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSectionIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
/* Parents `child` into the section; hidden when the section is collapsed. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionAddChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);
/* Detaches `child` from the section, if it is a child. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionRemoveChild(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);
/* Shares the check box's registration table and ToggleCallback contract; a
 * NULL callback removes the registration. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSectionSetStateChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);
/* Test helper: flip the expanded state and fire the header's real action. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateSectionToggle(JNIEnv *env,
    jobject thiz, jlong handle);

/* ---- split pane (NSSplitView) ---- */
/* A split pane is a container that divides its area into panes separated by a
 * divider the user can drag. The handle is the NSSplitView. The orientation is
 * fixed at creation: Horizontal (panes side by side) is a vertical split view
 * in AppKit terms, Vertical (panes stacked) the opposite. `enabled` is the
 * user intent remembered natively (the NSSplitView is an NSView, not an
 * NSControl). The divider position is measured from the leading edge — the
 * left edge when Horizontal, the top edge when Vertical (the split view is
 * flipped, probe-verified); it reads as 0 and writes are ignored when the
 * split view holds fewer than two panes, and a position the panes cannot
 * honour is clamped, as dragging the divider there would be. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nSplitPaneCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h, jint orientation);
/* Parents `pane` into the split view and re-tiles the panes so they, plus the
 * dividers between them, fill the split view again. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneAddPane(JNIEnv *env, jobject thiz,
    jlong handle, jlong pane);
/* Detaches `pane` from the split view and re-tiles the remaining panes. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneRemovePane(JNIEnv *env, jobject thiz,
    jlong handle, jlong pane);
/* The position of the first divider, from the leading edge; 0 when the split
 * view holds fewer than two panes. */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nSplitPaneGetDividerPosition(JNIEnv *env,
    jobject thiz, jlong handle);
/* A position the panes cannot honour is clamped; writing when the split view
 * holds fewer than two panes is ignored. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneSetDividerPosition(JNIEnv *env,
    jobject thiz, jlong handle, jint position);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSplitPaneIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nSplitPaneIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the 4-element jintArray `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSplitPaneGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);

/* ---- toolbar (NSToolbar) ---- */
/* A toolbar is window-attached, not view-parented: the handle is the NSToolbar,
 * attached with window.toolbar (the window retains it). NSToolbar is
 * delegate-driven — its items are read-only and come from the delegate's
 * toolbarDefaultItemIdentifiers: / toolbarAllowedItemIdentifiers: /
 * toolbar:itemForItemIdentifier:willBeInsertedIntoToolbar: hooks, so a
 * delegate target owns the item list. The toolbar's own `delegate` property is
 * weak, so that target keeps itself alive by its own retain; the disposal
 * module detaches and releases it. Item clicks route through the generic click
 * dispatcher (nSetActionCallback / osui_fire_click) like a button and a menu
 * item — no new callback machinery is introduced here. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nToolbarCreate(JNIEnv *env, jobject thiz,
    jlong window);
/* Appends a bordered, clickable item titled `title` and returns its handle. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nToolbarAddItem(JNIEnv *env, jobject thiz,
    jlong handle, jstring title);
/* Removes an item the toolbar holds; an item it does not hold is left alone. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nToolbarRemoveItem(JNIEnv *env, jobject thiz,
    jlong handle, jlong item);
/* The number of items the toolbar currently holds. */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nToolbarGetItemCount(JNIEnv *env, jobject thiz,
    jlong handle);
/* The toolbar's own visibility (an item's `visible` is read-only, so it is
 * not exposed). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nToolbarSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nToolbarIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
/* An item's title — the label the toolbar shows for it. */
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nToolbarItemGetTitle(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nToolbarItemSetTitle(JNIEnv *env,
    jobject thiz, jlong handle, jstring title);

/* ---- status bar (composite: a bottom strip in the window) ---- */
/* AppKit has no dedicated per-window status bar, so the bridge builds one from
 * a container view pinned to the bottom of the window's content view holding a
 * label that carries the message (the same composite trick the rating control
 * uses). The handle is the container; the message label is the container's only
 * subview and is found by looking that subview up, so no target or registry
 * entry is needed and the disposal module's generic view branch releases it.
 * The status bar carries no state of its own and fires no events. */
/* Creates the strip and attaches it to `window`, spanning the content view's
 * width and pinned to its bottom; returns the container's handle. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nStatusBarCreate(JNIEnv *env, jobject thiz,
    jlong window);
/* The message the bar shows, read off the label's string value. */
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nStatusBarGetMessage(JNIEnv *env,
    jobject thiz, jlong handle);
/* Replaces the message (a silent, programmatic write). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStatusBarSetMessage(JNIEnv *env, jobject thiz,
    jlong handle, jstring message);
/* The strip's own visibility (hiding it hides the whole strip). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nStatusBarSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nStatusBarIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);

/* ---- viewport (composite: a scroll surface filling the window) ---- */
/* A viewport is a window-attached scroll surface: an NSScrollView attached to
 * the window's content view and pinned to fill it (by its autoresizing mask),
 * so it carries no geometry of its own. It is distinct from the scroller (a
 * parented scrollable content container): the viewport belongs to the window
 * and fills it. The handle is the NSScrollView — a plain one, with no subclass,
 * target or registry entry — so the disposal module's generic view branch
 * releases it. The viewport holds at most one piece of content, adopted as the
 * scroll view's document view (the scroller's mechanism), and fires no events
 * of its own. */
/* Creates the scroll surface attached to `window`, filling its content view;
 * returns the scroll view's handle. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nViewportCreate(JNIEnv *env, jobject thiz,
    jlong window);
/* Adopts `child` as the content the viewport scrolls (the scroll view's
 * document view), replacing any content already held. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nViewportSetContent(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);
/* Detaches the content, if it is `child` (the content view is left alive). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nViewportRemoveContent(JNIEnv *env, jobject thiz,
    jlong handle, jlong child);
/* The surface's own visibility (hiding it hides the whole viewport). */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nViewportSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nViewportIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);

/* ---- screens (environment: the connected display surfaces) ---- */
/* A screen is an environment fact, not a widget: AppKit owns the NSScreen
 * objects and there is no handle to hold — every read is an index into
 * [NSScreen screens], guarded (an out-of-range index reads as an empty name,
 * a zero frame, a scale of 1.0 and not-main). The Scala side snapshots the
 * values it reads. The window query resolves a window's screen to its index
 * in the same enumeration, so the two share one ordering. Placement is the
 * caller's: AppKit has no setScreen: on NSWindow (probe-verified — an
 * unrecognized selector), so a window is moved onto a screen by setting its
 * frame within that screen's frame; [window screen] tracks the frame. */
/* The number of connected screens. */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nScreensCount(JNIEnv *env, jobject thiz);
/* The name of the screen at `index`, or the empty string. */
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nScreensGetName(JNIEnv *env, jobject thiz,
    jint index);
/* Writes {x, y, width, height} of the screen at `index` into `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nScreensGetBounds(JNIEnv *env, jobject thiz,
    jint index, jintArray out);
/* The screen's backing scale factor (pixels per point), or 1.0. */
JNIEXPORT jdouble JNICALL Java_osui_macos_JniBridge_nScreensGetScaleFactor(JNIEnv *env,
    jobject thiz, jint index);
/* Whether the screen at `index` hosts the menu bar. */
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nScreensIsMain(JNIEnv *env, jobject thiz,
    jint index);
/* The index of the screen `window` is on, or -1 when it has none. */
JNIEXPORT jint JNICALL Java_osui_macos_JniBridge_nWindowScreenIndex(JNIEnv *env, jobject thiz,
    jlong window);

/* ---- calendar view (composite: a month grid of day buttons) ---- */
/* AppKit has no calendar view (probe-verified: the NSCalendarView header is
 * absent from every SDK and the class is not registered at runtime), so the
 * bridge builds one from a composite widget (the same trick the rating
 * control uses): a container view — the handle — holding a month header
 * (previous / next buttons and a month label), a row of weekday labels and a
 * 7×6 grid of day buttons tagged with their 0-based cell index. The grid is
 * laid out by deterministic Gregorian arithmetic (weeks start on Sunday); the
 * selected day is drawn in the pushed-on state. A day click is a date change
 * and reports through the shared date-change dispatch (the date picker's
 * registration table), carrying both the instant it replaced and the new one;
 * a programmatic write is silent. Month navigation moves the display only and
 * reports nothing. */
/* Creates the calendar inside `parent`, using the given frame. The selection
 * starts at the current instant and the display shows its month. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nCalendarCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
/* The selected instant, as epoch milliseconds. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nCalendarGetSelectedDate(JNIEnv *env,
    jobject thiz, jlong handle);
/* Moves the selection to `millis` without firing an event, and moves the
 * display to the instant's month. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarSetSelectedDate(JNIEnv *env,
    jobject thiz, jlong handle, jlong millis);
/* The container (a plain NSView) has no native disabled state, so the user's
 * enabled intent is applied to every button and remembered on the target. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarSetEnabled(JNIEnv *env,
    jobject thiz, jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCalendarIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
/* Visibility and geometry apply to the container: it is the widget on screen,
 * so hiding or moving it hides or moves the whole grid. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarSetVisible(JNIEnv *env,
    jobject thiz, jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nCalendarIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarSetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jint x, jint y, jint w, jint h);
/* Writes {x, y, width, height} into the supplied 4-element int array. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarGetBounds(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);
/* Writes {year, month} — both 1-based — of the displayed month into `out`. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarGetDisplayedMonth(JNIEnv *env,
    jobject thiz, jlong handle, jintArray out);
/* Moves the display one month back / forward; reports nothing. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarShowPreviousMonth(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarShowNextMonth(JNIEnv *env,
    jobject thiz, jlong handle);
/* Registers the Scala date-change callback for the calendar's handle; a NULL
 * callback removes it. Shares the date picker's registration table and
 * DateCallback contract: a calendar pick is a date change. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nCalendarSetValueChangedCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);
/* Test helper: pick `millis` as if the user clicked it — the display moves to
 * the instant's month and the day button's real action is sent, so
 * registration and dispatch are genuinely exercised. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateCalendarSelect(JNIEnv *env,
    jobject thiz, jlong handle, jlong millis);

/* ---- timer / periodic callback ---- */
/* A timer is headless — no view, no geometry, no parent: it is a periodic
 * callback, not a widget. The handle is the timer's target object. A fresh
 * timer starts suspended (a fresh GCD dispatch source starts suspended,
 * probe-verified): `start` is what makes it tick, and the first tick lands a
 * full interval after `start` (`start` re-arms the deadline — probe-verified).
 * The interval is fixed at creation; a non-positive interval clamps to 1 ms.
 * The tick fires on the timer's own GCD queue and reports through its own
 * TickCallback contract, because a tick is neither a click nor a value change. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nTimerCreate(JNIEnv *env, jobject thiz,
    jint intervalMs);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTimerStart(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTimerStop(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nTimerIsRunning(JNIEnv *env,
    jobject thiz, jlong handle);
/* Associates `callback` (an osui/macos/TickCallback) with a timer's native
 * handle; a NULL callback removes the registration. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nTimerSetTickCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);

/* ---- accessibility (labels, roles) ---- */
/* The accessibility label / role hooks are shared by every widget: the handle
 * is any widget's native object (an NSView, an NSControl or an NSWindow), and
 * the accessibility selectors are read and written generically, so one pair of
 * functions serves every widget. A fresh widget's role is "AXUnknown" and its
 * label is empty (probe-verified); both round-trip exactly. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAccessibilitySetLabel(JNIEnv *env, jobject thiz,
    jlong handle, jstring label);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nAccessibilityGetLabel(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAccessibilitySetRole(JNIEnv *env, jobject thiz,
    jlong handle, jstring role);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nAccessibilityGetRole(JNIEnv *env,
    jobject thiz, jlong handle);

/* ---- keyboard events ---- */
/* A keyboard component is a focusable NSControl that reports key presses and
 * releases: its keyDown:/keyUp: overrides fire when the component has keyboard
 * focus (it is the window's first responder and the window is key). AppKit
 * routes real key events to the first responder, which does not settle
 * headlessly, so the simulate helpers synthesise an NSEvent and invoke the
 * handler directly — probe-verified to fire synchronously with no run loop and
 * no key window. The key has no text of its own (it is a focus target, not a
 * display); the modifiers ride as the osui.common.KeyModifiers bitmask, which
 * the native layer maps onto the toolkit's flags. One KeyCallback carries both
 * directions; the fire dispatcher picks the down or the up method. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nKeyboardCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nKeyboardSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nKeyboardIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nKeyboardSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nKeyboardIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nKeyboardSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nKeyboardGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
/* Associates `callback` (an osui/macos/KeyCallback) with a keyboard's native
 * handle; a NULL callback removes the registration. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nKeyboardSetKeyCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);
/* Presses / releases `key` (keyCode `keyCode`, modifiers `modifiers`) as if
 * the user did, routing the event through the same callback the real key
 * reaches. For tests. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateKeyDown(JNIEnv *env, jobject thiz,
    jlong handle, jstring key, jint keyCode, jint modifiers);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateKeyUp(JNIEnv *env, jobject thiz,
    jlong handle, jstring key, jint keyCode, jint modifiers);

/* ---- focus events ---- */
/* A focus component is a focusable NSControl that reports keyboard focus
 * gained / lost: its becomeFirstResponder / resignFirstResponder overrides —
 * the real AppKit focus hooks — fire when the component takes or relinquishes
 * first-responder status. AppKit's real first-responder assignment
 * (makeFirstResponder:) does not settle headlessly, so the simulate helpers
 * invoke the hooks directly — probe-verified to fire synchronously with no run
 * loop and no key window. The component has no text of its own (it is a focus
 * target, not a display). One FocusCallback carries both directions; the fire
 * dispatcher picks the gained or the lost method. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nFocusCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFocusSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFocusIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFocusSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nFocusIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFocusSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFocusGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
/* Associates `callback` (an osui/macos/FocusCallback) with a focus component's
 * native handle; a NULL callback removes the registration. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nFocusSetFocusCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);
/* Gives / takes focus as if the user did, routing the change through the same
 * callback the real focus change reaches. For tests. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateFocusGained(JNIEnv *env, jobject thiz,
    jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateFocusLost(JNIEnv *env, jobject thiz,
    jlong handle);

/* ---- mouse events ---- */
/* A mouse component is an NSControl subclass that reports pointer gestures:
 * its mouseDown:/mouseUp:/mouseMoved:/mouseDragged: overrides fire when the
 * pointer acts on the component (no focus needed — the pointer acts on
 * whichever component is under it). AppKit routes real mouse events to the
 * view under the cursor, which does not settle headlessly, so the simulate
 * helpers synthesise an NSEvent and invoke the handler directly —
 * probe-verified to fire synchronously with no run loop and no key window.
 * The helpers take the point in the component's own coordinate space and
 * convert it onto the window for the synthesised event, so the real handler's
 * window->local conversion lands exactly on the point the caller passed
 * (probe-verified, fractional coordinates included). The button is derived
 * from the event's TYPE, not its buttonNumber (a synthesised right-mouse-down
 * reports buttonNumber 0 — the factory has no button parameter); the
 * coordinates ride as doubles and the modifiers as the
 * osui.common.KeyModifiers bitmask, which the native layer maps onto the
 * toolkit's flags. Drag-and-drop is the pointer input's other half: the
 * component registers for the string drag type at creation and reports the
 * dropped payload's text from performDragOperation:, which the simulate
 * helper drives with a minimal NSDraggingInfo stand-in (probe-verified). One
 * MouseCallback carries every gesture plus the drop; the fire dispatcher
 * picks the method from the gesture kind. */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nMouseCreate(JNIEnv *env, jobject thiz,
    jlong parent, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseSetEnabled(JNIEnv *env, jobject thiz,
    jlong handle, jboolean enabled);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nMouseIsEnabled(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseSetVisible(JNIEnv *env, jobject thiz,
    jlong handle, jboolean visible);
JNIEXPORT jboolean JNICALL Java_osui_macos_JniBridge_nMouseIsVisible(JNIEnv *env,
    jobject thiz, jlong handle);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseGetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jintArray out);
/* Associates `callback` (an osui/macos/MouseCallback) with a mouse component's
 * native handle; a NULL callback removes the registration. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseSetMouseCallback(JNIEnv *env,
    jobject thiz, jlong handle, jobject callback);
/* Presses / releases the `button` (osui.common.MouseButton jniValue) at the
 * point (`x`, `y`) in the component's own coordinate space, with `clickCount`
 * clicks and `modifiers` held, as if the user did, routing the event through
 * the same callback the real gesture reaches. For tests. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMousePress(JNIEnv *env, jobject thiz,
    jlong handle, jdouble x, jdouble y, jint button, jint clickCount, jint modifiers);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMouseRelease(JNIEnv *env, jobject thiz,
    jlong handle, jdouble x, jdouble y, jint button, jint clickCount, jint modifiers);
/* Moves the pointer to the point (`x`, `y`) in the component's own coordinate
 * space with `modifiers` held, as if the user did. For tests. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMouseMove(JNIEnv *env, jobject thiz,
    jlong handle, jdouble x, jdouble y, jint modifiers);
/* Drags the `button` (osui.common.MouseButton jniValue) to the point (`x`,
 * `y`) in the component's own coordinate space with `modifiers` held, as if
 * the user did. For tests. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateMouseDrag(JNIEnv *env, jobject thiz,
    jlong handle, jdouble x, jdouble y, jint button, jint modifiers);
/* Drops `data` onto the component as if the user dropped it, routing the drop
 * through the same callback the real drop reaches. For tests. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateDrop(JNIEnv *env, jobject thiz,
    jlong handle, jstring data);
/* The payload a drag started on the component carries — what a drag session
 * writes onto the drag pasteboard. An empty payload (the default) means drags
 * are not sessions: mouseDragged: only reports the gesture. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nMouseSetDragPayload(JNIEnv *env, jobject thiz,
    jlong handle, jstring payload);
JNIEXPORT jstring JNICALL Java_osui_macos_JniBridge_nMouseGetDragPayload(JNIEnv *env, jobject thiz,
    jlong handle);

#ifdef __cplusplus
}
#endif

#endif /* OSUI_JNI_H */
