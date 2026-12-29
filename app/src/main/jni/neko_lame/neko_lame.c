/*
 * JNI wrapper around LAME (libmp3lame) used by Mp3Encoder.kt.
 *
 * The encoder receives 16-bit PCM frames (mono: frames samples, stereo: interleaved
 * left/right) and writes MP3 bytes into the caller-provided byte array.
 */
#include <jni.h>
#include <stdint.h>
#include <lame.h>

JNIEXPORT jlong JNICALL
Java_com_amaze_filemanager_ui_media_Mp3Encoder_nativeCreate(
        JNIEnv *env, jobject thiz, jint sampleRate, jint channels) {
    (void) env;
    (void) thiz;
    if (channels != 1 && channels != 2) {
        return 0;
    }
    lame_t lame = lame_init();
    if (lame == NULL) {
        return 0;
    }
    lame_set_num_channels(lame, channels);
    lame_set_in_samplerate(lame, sampleRate);
    int outRate = 44100;
    switch (sampleRate) {
        case 8000:
        case 11025:
        case 12000:
        case 16000:
        case 22050:
        case 24000:
        case 32000:
        case 44100:
        case 48000:
            outRate = sampleRate;
            break;
        default:
            break;
    }
    lame_set_out_samplerate(lame, outRate);
    lame_set_brate(lame, channels == 1 ? 128 : 192);
    lame_set_mode(lame, channels == 1 ? MONO : JOINT_STEREO);
    lame_set_quality(lame, 5);
    lame_set_VBR(lame, vbr_off);
    lame_set_bWriteVbrTag(lame, 0);
    if (lame_init_params(lame) < 0) {
        lame_close(lame);
        return 0;
    }
    return (jlong) (intptr_t) lame;
}

JNIEXPORT jint JNICALL
Java_com_amaze_filemanager_ui_media_Mp3Encoder_nativeEncode(
        JNIEnv *env, jobject thiz, jlong handle, jshortArray pcm, jint frames,
        jbyteArray out) {
    (void) thiz;
    lame_t lame = (lame_t) (intptr_t) handle;
    if (lame == NULL || frames <= 0) {
        return -1;
    }
    jsize pcmLen = (*env)->GetArrayLength(env, pcm);
    jsize outLen = (*env)->GetArrayLength(env, out);
    int channels = lame_get_num_channels(lame);
    if (pcmLen < frames * channels) {
        return -1;
    }
    jshort *pcmPtr = (*env)->GetShortArrayElements(env, pcm, NULL);
    if (pcmPtr == NULL) {
        return -1;
    }
    jbyte *outPtr = (*env)->GetByteArrayElements(env, out, NULL);
    if (outPtr == NULL) {
        (*env)->ReleaseShortArrayElements(env, pcm, pcmPtr, JNI_ABORT);
        return -1;
    }
    int written;
    if (channels == 1) {
        written = lame_encode_buffer(
                lame, pcmPtr, pcmPtr, frames, (unsigned char *) outPtr, outLen);
    } else {
        written = lame_encode_buffer_interleaved(
                lame, pcmPtr, frames, (unsigned char *) outPtr, outLen);
    }
    (*env)->ReleaseByteArrayElements(env, out, outPtr, 0);
    (*env)->ReleaseShortArrayElements(env, pcm, pcmPtr, JNI_ABORT);
    return written;
}

JNIEXPORT jint JNICALL
Java_com_amaze_filemanager_ui_media_Mp3Encoder_nativeFlush(
        JNIEnv *env, jobject thiz, jlong handle, jbyteArray out) {
    (void) thiz;
    lame_t lame = (lame_t) (intptr_t) handle;
    if (lame == NULL) {
        return -1;
    }
    jsize outLen = (*env)->GetArrayLength(env, out);
    jbyte *outPtr = (*env)->GetByteArrayElements(env, out, NULL);
    if (outPtr == NULL) {
        return -1;
    }
    int written = lame_encode_flush(lame, (unsigned char *) outPtr, outLen);
    (*env)->ReleaseByteArrayElements(env, out, outPtr, 0);
    return written;
}

JNIEXPORT void JNICALL
Java_com_amaze_filemanager_ui_media_Mp3Encoder_nativeClose(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void) env;
    (void) thiz;
    lame_t lame = (lame_t) (intptr_t) handle;
    if (lame != NULL) {
        lame_close(lame);
    }
}
