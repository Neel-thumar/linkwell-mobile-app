// The bridge between OwnEar.kt and TinyASR (tinyasr.h, tinylid.h). Built by tools/build_tinyasr.sh, not by Gradle.
// Text goes back as UTF-8 bytes: JNI's own strings use another encoding.
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"
#include "tinylid.h"

#define FN(ret, name) JNIEXPORT ret JNICALL Java_com_linkwell_app_voice_TinyAsr_##name
#define P(type, h) ((type *)(intptr_t)(h))

static jbyteArray bytes(JNIEnv *e, const char *s) {
  if (s == NULL) return NULL;
  jsize n = (jsize)strlen(s);
  jbyteArray a = (*e)->NewByteArray(e, n);
  if (a != NULL) (*e)->SetByteArrayRegion(e, a, 0, n, (const jbyte *)s);
  return a;
}

static uint8_t *slurp(const char *path, size_t *n) {
  FILE *f = fopen(path, "rb");
  if (f == NULL) return NULL;
  uint8_t *b = NULL;
  if (fseek(f, 0, SEEK_END) == 0) {
    long size = ftell(f);
    if (size > 0 && fseek(f, 0, SEEK_SET) == 0 && (b = malloc((size_t)size)) != NULL) {
      *n = fread(b, 1, (size_t)size, f);
      if (*n != (size_t)size) { free(b); b = NULL; }
    }
  }
  fclose(f);
  return b;
}

// The calling thread stays on the fast cores and TinyASR's helpers follow it (advice in tinyasr.h). Returns their number, 0: unknown.
FN(jint, pin)(JNIEnv *e, jobject o) {
  int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
  for (; n < CPU_SETSIZE; n++) {
    char path[64];
    snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
    FILE *f = fopen(path, "r");
    if (f == NULL) break;
    if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
    fclose(f);
    if (cap[n] > max) max = cap[n];
  }
  cpu_set_t set;
  CPU_ZERO(&set);
  for (int i = 0; i < n; i++) if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
  if (big > 0 && sched_setaffinity(0, sizeof set, &set) != 0) return 0;
  return big;
}

FN(jlong, load)(JNIEnv *e, jobject o, jstring model, jstring vad, jint threads) {
  const char *a = (*e)->GetStringUTFChars(e, model, NULL), *b = (*e)->GetStringUTFChars(e, vad, NULL);
  char err[256];
  tinyasr_models *m = a && b ? tinyasr_load_file(a, b, err, sizeof err) : NULL;
  if (a) (*e)->ReleaseStringUTFChars(e, model, a);
  if (b) (*e)->ReleaseStringUTFChars(e, vad, b);
  if (m != NULL) tinyasr_set_threads(m, (uint32_t)threads);
  return (jlong)(intptr_t)m;
}
FN(void, free)(JNIEnv *e, jobject o, jlong m) { tinyasr_free(P(tinyasr_models, m)); }

FN(jlong, open)(JNIEnv *e, jobject o, jlong m, jstring lang) {
  const char *l = (*e)->GetStringUTFChars(e, lang, NULL);
  if (l == NULL) return 0;
  char err[256];
  tinyasr_file *f = tinyasr_file_new(P(tinyasr_models, m), l, 0, err, sizeof err);
  (*e)->ReleaseStringUTFChars(e, lang, l);
  return (jlong)(intptr_t)f;
}
FN(void, push)(JNIEnv *e, jobject o, jlong f, jfloatArray pcm, jint from, jint n) {
  if (from < 0 || n <= 0 || from > (*e)->GetArrayLength(e, pcm) - n) return;
  float *x = malloc((size_t)n * sizeof *x);
  if (x == NULL) return;
  (*e)->GetFloatArrayRegion(e, pcm, from, n, x);
  tinyasr_file_push(P(tinyasr_file, f), x, (size_t)n);
  free(x);
}
FN(void, finish)(JNIEnv *e, jobject o, jlong f) { tinyasr_file_finish(P(tinyasr_file, f)); }
// The next finished piece as JSON, or null.
FN(jbyteArray, next)(JNIEnv *e, jobject o, jlong f) { return bytes(e, tinyasr_file_next(P(tinyasr_file, f))); }
FN(void, close)(JNIEnv *e, jobject o, jlong f) { tinyasr_file_free(P(tinyasr_file, f)); }

FN(jlong, lidLoad)(JNIEnv *e, jobject o, jstring model, jstring vad, jint threads) {
  const char *a = (*e)->GetStringUTFChars(e, model, NULL), *b = (*e)->GetStringUTFChars(e, vad, NULL);
  size_t n = 0, k = 0;
  uint8_t *x = a ? slurp(a, &n) : NULL, *y = b ? slurp(b, &k) : NULL;
  TinylidModel *m = x && y ? tinylid_load(x, n) : NULL;
  if (m != NULL && tinylid_set_vad(m, y, k) != 0) { tinylid_free(m); m = NULL; }
  if (m != NULL) tinylid_set_threads(m, (uint32_t)threads);
  free(x); free(y);
  if (a) (*e)->ReleaseStringUTFChars(e, model, a);
  if (b) (*e)->ReleaseStringUTFChars(e, vad, b);
  return (jlong)(intptr_t)m;
}
FN(void, lidFree)(JNIEnv *e, jobject o, jlong m) { tinylid_free(P(TinylidModel, m)); }
// Which of the comma-separated candidates is spoken; null: no speech.
FN(jbyteArray, detect)(JNIEnv *e, jobject o, jlong m, jfloatArray pcm, jint n, jstring candidates) {
  if (n <= 0 || n > (*e)->GetArrayLength(e, pcm)) return NULL;
  const char *c = (*e)->GetStringUTFChars(e, candidates, NULL);
  float *x = c ? (*e)->GetFloatArrayElements(e, pcm, NULL) : NULL;
  char lang[32] = "";
  int r = x ? tinylid_detect(P(TinylidModel, m), x, (size_t)n, c, lang, sizeof lang, NULL) : 0;
  if (x) (*e)->ReleaseFloatArrayElements(e, pcm, x, JNI_ABORT);
  if (c) (*e)->ReleaseStringUTFChars(e, candidates, c);
  return r == 1 ? bytes(e, lang) : NULL;
}
// How many of these samples are speech.
FN(jint, speech)(JNIEnv *e, jobject o, jlong m, jfloatArray pcm, jint from, jint n) {
  if (from < 0 || n <= 0 || from > (*e)->GetArrayLength(e, pcm) - n) return 0;
  float *x = malloc((size_t)n * 2 * sizeof *x);
  if (x == NULL) return 0;
  (*e)->GetFloatArrayRegion(e, pcm, from, n, x);
  int64_t r = tinylid_speech(P(TinylidModel, m), x, (size_t)n, x + n);
  free(x);
  return r > 0 ? (jint)r : 0;
}
