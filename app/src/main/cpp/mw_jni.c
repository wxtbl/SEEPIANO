#include <jni.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>

extern int mw_init(int sample_rate);
extern void mw_shutdown(void);
extern int mw_load_sf2(const char* path);
extern void mw_unload_sf2(void);
extern int mw_has_font(void);
extern int mw_preset_count(void);
extern int mw_preset_info(int index, char* name_out, int name_cap, int* bank_out, int* program_out);
extern int mw_select_preset(int index);
extern int mw_set_song(const double* t_on, const double* t_off, const int* keys, const int* vels,
                       int count, double duration);
extern int mw_update_song(const double* t_on, const double* t_off, const int* keys, const int* vels,
                          int count, double duration);
extern void mw_preview_note(int key, int vel);
extern void mw_play(void);
extern void mw_pause(void);
extern void mw_seek(double seconds);
extern void mw_set_rate(double rate);
extern double mw_get_position(void);
extern double mw_get_duration(void);
extern int mw_is_playing(void);
extern int mw_get_sample_rate(void);

JNIEXPORT jint JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeInit(JNIEnv* env, jobject thiz, jint sampleRate) {
    (void)env;
    (void)thiz;
    return (jint)mw_init((int)sampleRate);
}

JNIEXPORT void JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeShutdown(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    mw_shutdown();
}

JNIEXPORT jint JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeLoadSf2(JNIEnv* env, jobject thiz, jstring path) {
    (void)thiz;
    if (!path) return -10;
    const char* cpath = (*env)->GetStringUTFChars(env, path, NULL);
    if (!cpath) return -10;
    int rc = mw_load_sf2(cpath);
    (*env)->ReleaseStringUTFChars(env, path, cpath);
    return (jint)rc;
}

JNIEXPORT void JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeUnloadSf2(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    mw_unload_sf2();
}

JNIEXPORT jboolean JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeHasFont(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return mw_has_font() != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativePresetCount(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return (jint)mw_preset_count();
}

JNIEXPORT jstring JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativePresetInfo(
    JNIEnv* env, jobject thiz, jint index, jintArray bankAndProgramOut) {
    (void)thiz;
    char nameBuf[128];
    int bank = 0;
    int program = 0;
    int rc = mw_preset_info((int)index, nameBuf, (int)sizeof(nameBuf), &bank, &program);
    if (rc != 0) return NULL;
    if (bankAndProgramOut != NULL && (*env)->GetArrayLength(env, bankAndProgramOut) >= 2) {
        jint tmp[2] = {(jint)bank, (jint)program};
        (*env)->SetIntArrayRegion(env, bankAndProgramOut, 0, 2, tmp);
    }
    return (*env)->NewStringUTF(env, nameBuf);
}

JNIEXPORT jint JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeSelectPreset(JNIEnv* env, jobject thiz, jint index) {
    (void)env;
    (void)thiz;
    return (jint)mw_select_preset((int)index);
}

static jint send_song_common(JNIEnv* env, jdoubleArray tOnArr, jdoubleArray tOffArr,
                             jintArray keysArr, jintArray velsArr, jint count,
                             jdouble duration, int isUpdate) {
    if (count < 0) return -1;
    if (count == 0) {
        return isUpdate
            ? (jint)mw_update_song(NULL, NULL, NULL, NULL, 0, (double)duration)
            : (jint)mw_set_song(NULL, NULL, NULL, NULL, 0, (double)duration);
    }
    if (!tOnArr || !tOffArr || !keysArr || !velsArr) return -2;

    jdouble* tOn = (*env)->GetDoubleArrayElements(env, tOnArr, NULL);
    jdouble* tOff = (*env)->GetDoubleArrayElements(env, tOffArr, NULL);
    jint* keys = (*env)->GetIntArrayElements(env, keysArr, NULL);
    jint* vels = (*env)->GetIntArrayElements(env, velsArr, NULL);

    jint rc = -3;
    if (tOn && tOff && keys && vels) {
        int* keysInt = (int*)malloc(sizeof(int) * (size_t)count);
        int* velsInt = (int*)malloc(sizeof(int) * (size_t)count);
        if (keysInt && velsInt) {
            for (int i = 0; i < (int)count; i++) {
                keysInt[i] = (int)keys[i];
                velsInt[i] = (int)vels[i];
            }
            rc = isUpdate
                ? (jint)mw_update_song(tOn, tOff, keysInt, velsInt, (int)count, (double)duration)
                : (jint)mw_set_song(tOn, tOff, keysInt, velsInt, (int)count, (double)duration);
        }
        free(keysInt);
        free(velsInt);
    }

    if (tOn) (*env)->ReleaseDoubleArrayElements(env, tOnArr, tOn, JNI_ABORT);
    if (tOff) (*env)->ReleaseDoubleArrayElements(env, tOffArr, tOff, JNI_ABORT);
    if (keys) (*env)->ReleaseIntArrayElements(env, keysArr, keys, JNI_ABORT);
    if (vels) (*env)->ReleaseIntArrayElements(env, velsArr, vels, JNI_ABORT);
    return rc;
}

JNIEXPORT jint JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeSetSong(
    JNIEnv* env, jobject thiz, jdoubleArray tOn, jdoubleArray tOff,
    jintArray keys, jintArray vels, jint count, jdouble duration) {
    (void)thiz;
    return send_song_common(env, tOn, tOff, keys, vels, count, duration, 0);
}

JNIEXPORT jint JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeUpdateSong(
    JNIEnv* env, jobject thiz, jdoubleArray tOn, jdoubleArray tOff,
    jintArray keys, jintArray vels, jint count, jdouble duration) {
    (void)thiz;
    return send_song_common(env, tOn, tOff, keys, vels, count, duration, 1);
}

JNIEXPORT void JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativePreviewNote(
    JNIEnv* env, jobject thiz, jint key, jint vel) {
    (void)env;
    (void)thiz;
    mw_preview_note((int)key, (int)vel);
}

JNIEXPORT void JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativePlay(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    mw_play();
}

JNIEXPORT void JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativePause(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    mw_pause();
}

JNIEXPORT void JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeSeek(JNIEnv* env, jobject thiz, jdouble seconds) {
    (void)env;
    (void)thiz;
    mw_seek((double)seconds);
}

JNIEXPORT void JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeSetRate(JNIEnv* env, jobject thiz, jdouble rate) {
    (void)env;
    (void)thiz;
    mw_set_rate((double)rate);
}

JNIEXPORT jdouble JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeGetPosition(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return (jdouble)mw_get_position();
}

JNIEXPORT jdouble JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeGetDuration(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return (jdouble)mw_get_duration();
}

JNIEXPORT jboolean JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeIsPlaying(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return mw_is_playing() != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_seepiano_app_audio_NativeAudioBridge_nativeGetSampleRate(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return (jint)mw_get_sample_rate();
}
