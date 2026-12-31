#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <string.h>
#include "tinyasr.h"
#include "tinylid.h"

static int16_t *read_wav(const char *path, size_t *n_out, int *sr_out) {
    FILE *f = fopen(path, "rb"); if (!f) return NULL;
    fseek(f, 0, SEEK_END); long sz = ftell(f); fseek(f, 0, SEEK_SET);
    unsigned char *buf = malloc(sz); if (fread(buf, 1, sz, f) != (size_t)sz) { fclose(f); free(buf); return NULL; }
    fclose(f);
    if (sz < 44 || memcmp(buf, "RIFF", 4) || memcmp(buf + 8, "WAVE", 4)) { free(buf); return NULL; }
    int pos = 12, ch = 1, sr = 16000, bits = 16; const unsigned char *data = NULL; int dlen = 0;
    while (pos + 8 <= sz) {
        const unsigned char *id = buf + pos; int len = *(int *)(buf + pos + 4); pos += 8;
        if (!memcmp(id, "fmt ", 4)) { ch = *(short *)(buf + pos + 2); sr = *(int *)(buf + pos + 4); bits = *(short *)(buf + pos + 14); }
        else if (!memcmp(id, "data", 4)) { data = buf + pos; dlen = len; break; }
        pos += len + (len & 1);
    }
    if (!data || bits != 16) { free(buf); return NULL; }
    int n = dlen / 2; int16_t *pcm = malloc(n * 2); memcpy(pcm, data, n * 2);
    free(buf); *n_out = n; *sr_out = sr; return pcm;
}

int main(int argc, char **argv) {
    if (argc < 5) { fprintf(stderr, "usage: %s asr.tzf vad.onnx tinylid.bin lang wav\n", argv[0]); return 2; }
    const char *asr = argv[1], *vad = argv[2], *lidpath = argv[3], *lang = argv[4], *wav = argv[5];
    size_t n16 = 0; int sr = 0;
    int16_t *pcm16 = read_wav(wav, &n16, &sr);
    if (!pcm16) { fprintf(stderr, "wav read fail\n"); return 1; }
    float *pcm = malloc(n16 * sizeof(float));
    for (size_t i = 0; i < n16; i++) pcm[i] = pcm16[i] / 32768.0f;
    free(pcm16);
    char err[512] = {0};
    tinyasr_models *m = tinyasr_load_file(asr, vad, err, sizeof err);
    if (!m) { fprintf(stderr, "load models fail: %s\n", err); return 1; }
    tinyasr_set_threads(m, 4);
    // LID
    FILE *fl = fopen(lidpath, "rb"); fseek(fl, 0, SEEK_END); long lsz = ftell(fl); fseek(fl, 0, SEEK_SET);
    unsigned char *lb = malloc(lsz); fread(lb, 1, lsz, fl); fclose(fl);
    TinylidModel *lid = tinylid_load(lb, lsz); free(lb);
    fprintf(stderr, "lid langs: %u\n", lid ? tinylid_num_languages(lid) : 0);
    if (lid) {
      uint32_t nl = tinylid_num_languages(lid);
      float *probs = malloc(nl * sizeof(float));
      size_t use = n16 < 24000 ? n16 : 24000; // 1.5s
      if (tinyasr_version() && tinylid_predict(lid, pcm, use, sr, 0, probs) == 0) {
        // print top 5
        for (int k = 0; k < 5; k++) { uint32_t best = 0; float bp = -1; for (uint32_t i = 0; i < nl; i++) if (probs[i] > bp) { bp = probs[i]; best = i; } printf("LID %s %.3f\n", tinylid_language(lid, best), bp); probs[best] = -1; }
      }
      // detect among zh,en
      char outlang[32]; float p = 0; int r = tinylid_detect(lid, pcm, use, "zh,en", outlang, sizeof outlang, &p);
      printf("DETECT r=%d lang=%s p=%.3f\n", r, outlang, p);
      free(probs);
    }
    tinyasr_session *s = tinyasr_session_new(m, lang, NULL, 4, 0, err, sizeof err);
    if (!s) { fprintf(stderr, "session fail: %s\n", err); return 1; }
    fprintf(stderr, "chunk_ms=%u langs=%u\n", tinyasr_chunk_ms(m), tinyasr_lang_count(m));
    size_t chunk = (size_t)(tinyasr_chunk_ms(m) > 0 ? tinyasr_chunk_ms(m) : 100) * 16;
    for (size_t off = 0; off < n16; off += chunk) {
        size_t len = (n16 - off < chunk) ? n16 - off : chunk;
        const char *j = tinyasr_session_push(s, pcm + off, len);
        if (j && strlen(j) > 2) printf("PUSH t=%.2f %s\n", (off + len) / 16000.0, j);
    }
    const char *j = tinyasr_session_finish(s);
    printf("FINISH %s\n", j ? j : "(null)");
    tinyasr_session_free(s);
    tinyasr_free(m);
    if (lid) tinylid_free(lid);
    free(pcm);
    return 0;
}
