#ifndef OSUI_JNI_H
#define OSUI_JNI_H

/*
 * Hand-written JNI declarations for the os-ui macOS native module.
 * These mirror the @native methods in osui.macos.JniBridge and are
 * implemented in AppKit Objective-C in osui_macos.m.
 */

#include <jni.h>

#ifdef __cplusplus
extern "C" {
#endif

/* ---- application lifecycle ---- */
JNIEXPORT jlong JNICALL Java_osui_macos_JniBridge_nAppStart(JNIEnv *env, jobject thiz);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nRunLoop(JNIEnv *env, jobject thiz);
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nAppStop(JNIEnv *env, jobject thiz);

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

/* ---- events ---- */
/* Associate `callback` (an osui/macos/ActionCallback) with the native handle. */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSetActionCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback);

/* ---- test helpers ---- */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateClick(JNIEnv *env, jobject thiz,
    jlong handle);

#ifdef __cplusplus
}
#endif

#endif /* OSUI_JNI_H */