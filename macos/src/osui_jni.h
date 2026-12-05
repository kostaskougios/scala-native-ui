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
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nButtonSetBounds(JNIEnv *env, jobject thiz,
    jlong handle, jint x, jint y, jint w, jint h);

/* ---- events ---- */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSetActionCallback(JNIEnv *env, jobject thiz,
    jlong handle, jobject callback);

/* ---- test helpers ---- */
JNIEXPORT void JNICALL Java_osui_macos_JniBridge_nSimulateClick(JNIEnv *env, jobject thiz,
    jlong handle);

#ifdef __cplusplus
}
#endif

#endif /* OSUI_JNI_H */