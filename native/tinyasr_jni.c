/*
 * TinyASR JNI bridge for LocalInterp (Android).
 * Thin wrapper around tinyasr.h / tinylid.h (Apache-2.0, dkaraush/tinyasr).
 * All calls happen on Java worker threads; the C API is not thread-safe per object.
 */
#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "tinyasr.h"
#include "tinylid.h"

#define MAX_ERR 512
#define MAX_LID_JSON 8192

static void throw_runtime(JNIEnv *env, const char *msg) {
    jclass cls = (*env)->FindClass(env, "java/lang/RuntimeException");
    if (cls != NULL) {
        (*env)->ThrowNew(env, cls, msg ? msg : "native error");
    }
}

static uint8_t *read_all(const char *path, size_t *len_out) {
    FILE *f = fopen(path, "rb");
    if (f == NULL) return NULL;
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); return NULL; }
    long sz = ftell(f);
    if (sz < 0) { fclose(f); return NULL; }
    rewind(f);
    uint8_t *buf = (uint8_t *)malloc((size_t)sz + 1);
    if (buf == NULL) { fclose(f); return NULL; }
    size_t got = fread(buf, 1, (size_t)sz, f);
    fclose(f);
    if (got != (size_t)sz) { free(buf); return NULL; }
    *len_out = (size_t)sz;
    return buf;
}

JNIEXPORT jint JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeVersion(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    return (jint)tinyasr_version();
}

JNIEXPORT jlong JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeLoadModels(JNIEnv *env, jclass cls,
        jstring asr_path, jstring vad_path, jstring para_path) {
    (void)cls;
    const char *asr = (*env)->GetStringUTFChars(env, asr_path, NULL);
    const char *vad = (*env)->GetStringUTFChars(env, vad_path, NULL);
    const char *para = para_path == NULL ? NULL : (*env)->GetStringUTFChars(env, para_path, NULL);
    char err[MAX_ERR];
    err[0] = '\0';
    tinyasr_models *m = tinyasr_load_file(asr, vad, err, sizeof(err));
    if (m != NULL && para != NULL && para[0] != '\0') {
        char perr[MAX_ERR];
        perr[0] = '\0';
        if (tinyasr_set_para_file(m, para, perr, sizeof(perr)) != 1) {
            /* paragraph model is optional; keep running without it */
            fprintf(stderr, "tinyasr_set_para_file failed: %s\n", perr);
        }
    }
    if (asr) (*env)->ReleaseStringUTFChars(env, asr_path, asr);
    if (vad) (*env)->ReleaseStringUTFChars(env, vad_path, vad);
    if (para) (*env)->ReleaseStringUTFChars(env, para_path, para);
    if (m == NULL) {
        throw_runtime(env, err[0] ? err : "tinyasr_load_file failed");
        return 0;
    }
    return (jlong)(intptr_t)m;
}

JNIEXPORT void JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeFreeModels(JNIEnv *env, jclass cls, jlong ptr) {
    (void)env; (void)cls;
    if (ptr != 0) tinyasr_free((tinyasr_models *)(intptr_t)ptr);
}

JNIEXPORT void JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeSetThreads(JNIEnv *env, jclass cls, jlong ptr, jint n) {
    (void)env; (void)cls;
    if (ptr != 0) tinyasr_set_threads((tinyasr_models *)(intptr_t)ptr, n > 0 ? (uint32_t)n : 0);
}

JNIEXPORT jint JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeLangCount(JNIEnv *env, jclass cls, jlong ptr) {
    (void)env; (void)cls;
    if (ptr == 0) return 0;
    return (jint)tinyasr_lang_count((const tinyasr_models *)(intptr_t)ptr);
}

JNIEXPORT jstring JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeLang(JNIEnv *env, jclass cls, jlong ptr, jint i) {
    (void)cls;
    if (ptr == 0) return NULL;
    const char *lang = tinyasr_lang((const tinyasr_models *)(intptr_t)ptr, (uint32_t)i);
    return lang == NULL ? NULL : (*env)->NewStringUTF(env, lang);
}

JNIEXPORT jlong JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeNewSession(JNIEnv *env, jclass cls,
        jlong models_ptr, jstring lang_str, jint beam) {
    (void)cls;
    if (models_ptr == 0) return 0;
    const char *lang = (*env)->GetStringUTFChars(env, lang_str, NULL);
    char err[MAX_ERR];
    err[0] = '\0';
    tinyasr_session *s = tinyasr_session_new((const tinyasr_models *)(intptr_t)models_ptr, lang, NULL,
                                             (uint32_t)beam, 0, err, sizeof(err));
    if (lang) (*env)->ReleaseStringUTFChars(env, lang_str, lang);
    if (s == NULL) {
        throw_runtime(env, err[0] ? err : "tinyasr_session_new failed");
        return 0;
    }
    return (jlong)(intptr_t)s;
}

JNIEXPORT jstring JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativePush(JNIEnv *env, jclass cls,
        jlong session_ptr, jfloatArray pcm, jint n) {
    (void)cls;
    if (session_ptr == 0) return NULL;
    jsize len = (*env)->GetArrayLength(env, pcm);
    if (n > len) n = len;
    if (n < 0) n = 0;
    jfloat *buf = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (buf == NULL) return NULL;
    const char *res = tinyasr_session_push((tinyasr_session *)(intptr_t)session_ptr, buf, (size_t)n);
    (*env)->ReleaseFloatArrayElements(env, pcm, buf, JNI_ABORT);
    return (*env)->NewStringUTF(env, res ? res : "[]");
}

JNIEXPORT jstring JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeFinish(JNIEnv *env, jclass cls, jlong session_ptr) {
    (void)cls;
    if (session_ptr == 0) return NULL;
    const char *res = tinyasr_session_finish((tinyasr_session *)(intptr_t)session_ptr);
    return (*env)->NewStringUTF(env, res ? res : "[]");
}

JNIEXPORT void JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeFreeSession(JNIEnv *env, jclass cls, jlong ptr) {
    (void)env; (void)cls;
    if (ptr != 0) tinyasr_session_free((tinyasr_session *)(intptr_t)ptr);
}

JNIEXPORT jlong JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeLoadLid(JNIEnv *env, jclass cls,
        jstring lid_path, jstring vad_path) {
    (void)cls;
    const char *lp = (*env)->GetStringUTFChars(env, lid_path, NULL);
    const char *vp = (*env)->GetStringUTFChars(env, vad_path, NULL);
    size_t lid_len = 0, vad_len = 0;
    uint8_t *lid_buf = read_all(lp, &lid_len);
    uint8_t *vad_buf = read_all(vp, &vad_len);
    if (lp) (*env)->ReleaseStringUTFChars(env, lid_path, lp);
    if (vp) (*env)->ReleaseStringUTFChars(env, vad_path, vp);
    if (lid_buf == NULL || vad_buf == NULL) {
        free(lid_buf); free(vad_buf);
        throw_runtime(env, "cannot read tinylid or vad file");
        return 0;
    }
    TinylidModel *m = tinylid_load(lid_buf, lid_len);
    free(lid_buf);
    if (m == NULL) {
        free(vad_buf);
        throw_runtime(env, "tinylid_load failed (invalid model)");
        return 0;
    }
    tinylid_set_vad(m, vad_buf, vad_len);
    free(vad_buf);
    return (jlong)(intptr_t)m;
}

JNIEXPORT void JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeFreeLid(JNIEnv *env, jclass cls, jlong ptr) {
    (void)env; (void)cls;
    if (ptr != 0) tinylid_free((TinylidModel *)(intptr_t)ptr);
}

JNIEXPORT void JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeLidSetThreads(JNIEnv *env, jclass cls, jlong ptr, jint n) {
    (void)env; (void)cls;
    if (ptr != 0) tinylid_set_threads((TinylidModel *)(intptr_t)ptr, n > 0 ? (uint32_t)n : 0);
}

/* Returns JSON: {"zh":0.967,"en":0.005,"nospeech":0.000,...} for all tinylid classes. */
JNIEXPORT jstring JNICALL
Java_com_shixiuhai_localinterp_asr_TinyAsr_nativeLidPredict(JNIEnv *env, jclass cls,
        jlong lid_ptr, jfloatArray pcm, jint n) {
    (void)cls;
    if (lid_ptr == 0) return NULL;
    TinylidModel *m = (TinylidModel *)(intptr_t)lid_ptr;
    uint32_t nl = tinylid_num_languages(m);
    if (nl == 0 || nl > 256) return (*env)->NewStringUTF(env, "{}");
    jfloat *buf = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (buf == NULL) return NULL;
    float *probs = (float *)calloc(nl, sizeof(float));
    if (probs == NULL) {
        (*env)->ReleaseFloatArrayElements(env, pcm, buf, JNI_ABORT);
        return (*env)->NewStringUTF(env, "{}");
    }
    int rc = tinylid_predict(m, buf, (size_t)n, 16000, 0, probs);
    (*env)->ReleaseFloatArrayElements(env, pcm, buf, JNI_ABORT);
    if (rc != 0) {
        free(probs);
        throw_runtime(env, "tinylid_predict failed");
        return NULL;
    }
    char *json = (char *)malloc(MAX_LID_JSON);
    if (json == NULL) { free(probs); return (*env)->NewStringUTF(env, "{}"); }
    size_t off = (size_t)snprintf(json, MAX_LID_JSON, "{");
    for (uint32_t i = 0; i < nl; i++) {
        const char *code = tinylid_language(m, i);
        if (code == NULL) continue;
        int written = snprintf(json + off, MAX_LID_JSON - off, "%s\"%s\":%.4f", i == 0 ? "" : ",",
                               code, (double)probs[i]);
        if (written < 0 || (size_t)written >= MAX_LID_JSON - off) break;
        off += (size_t)written;
    }
    snprintf(json + off, MAX_LID_JSON - off, "}");
    free(probs);
    jstring out = (*env)->NewStringUTF(env, json);
    free(json);
    return out;
}
