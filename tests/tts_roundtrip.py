#!/usr/bin/env python3
"""TTS intelligibility check (back-ASR): synthesize a native sentence with each Piper voice in
the installed APK, pull the WAV, resample to 16 kHz and transcribe it with TinyASR on the host.
Reports normalized character error rate (CER) and recognized text. Run after installing the x86
test APK on emulator-5554 and building build/host/asr_cli (see docs/testing-plan.md)."""
import json, os, re, subprocess, sys, tempfile, time, wave
import numpy as np

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ADB = os.environ.get("ADB") or os.path.join(os.environ.get("ANDROID_SDK_ROOT", os.path.expanduser("~/android-sdk")),
                                             "platform-tools", "adb")
SERIAL = os.environ.get("SERIAL", "emulator-5554")
PKG = "com.shixiuhai.localinterp"
EXT = "/sdcard/Android/data/com.shixiuhai.localinterp/files"
T = os.path.join(ROOT, "models/tinyasr")
CLI = os.path.join(ROOT, "build/host/asr_cli")

# lang: (pairA, pairB, text, asr pack, asr lang code)
CASES = {
    "zh": ("zh", "en", "今天天气很好", "zh", "zh-Hans"),
    "en": ("zh", "en", "Where is the train station", "en-ru-uk", "en"),
    "uz": ("zh", "uz", "Bugun havo juda yaxshi", "uz", "uz-Latn"),
    "ru": ("en", "ru", "Привет, как дела", "en-ru-uk", "ru"),
    "uk": ("en", "uk", "Привіт, як справи", "en-ru-uk", "uk"),
    "ja": ("en", "ja", "今日はいい天気ですね", "ja", "ja"),
    "es": ("en", "es", "Hola, cómo estás", "en-es-it-pt", "es"),
    "fr": ("en", "fr", "Bonjour, comment allez-vous", "fr-de", "fr"),
    "de": ("en", "de", "Guten Tag, wie geht es Ihnen", "fr-de", "de"),
}


def adb(*a, timeout=120):
    return subprocess.run([ADB, "-s", SERIAL] + list(a), capture_output=True, text=True, timeout=timeout).stdout


def norm(s):
    return re.sub(r"[\s\W_]+", "", s.lower(), flags=re.UNICODE)


def cer(ref, hyp):
    a, b = norm(ref), norm(hyp)
    if not a:
        return 1.0
    dp = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        prev = dp[0]
        dp[0] = i
        for j, cb in enumerate(b, 1):
            cur = dp[j]
            dp[j] = min(dp[j] + 1, dp[j - 1] + 1, prev + (ca != cb))
            prev = cur
    return dp[len(b)] / len(a)


def resample16(src, dst):
    w = wave.open(src, "rb")
    sr, nch, sw = w.getframerate(), w.getnchannels(), w.getsampwidth()
    raw = w.readframes(w.getnframes())
    w.close()
    x = np.frombuffer(raw, dtype="<i2").astype(np.float32)
    if nch > 1:
        x = x.reshape(-1, nch).mean(axis=1)
    n = int(len(x) * 16000 / sr)
    y = np.interp(np.linspace(0, len(x) - 1, n), np.arange(len(x)), x).astype("<i2")
    o = wave.open(dst, "wb")
    o.setnchannels(1); o.setsampwidth(2); o.setframerate(16000); o.writeframes(y.tobytes()); o.close()


def main():
    langs = sys.argv[1:] or list(CASES)
    results = []
    for lang in langs:
        pa, pb, text, pack, code = CASES[lang]
        adb("shell", "am", "force-stop", PKG)
        adb("shell", "rm", "-f", f"{EXT}/text_test.log", f"{EXT}/text_test_out.wav")
        q = text.replace("'", "'\\''")
        adb("shell", "am start -n %s/.MainActivity --es autotest tts --es pairA %s --es pairB %s --es src %s --es text '%s'"
            % (PKG, pa, pb, lang, q))
        for _ in range(180):
            if adb("shell", f"[ -f {EXT}/text_test.log ] && echo yes").strip() == "yes":
                break
            time.sleep(1)
        tmp = tempfile.mkdtemp(prefix="ttsrt_")
        wav = os.path.join(tmp, "out.wav")
        adb("pull", f"{EXT}/text_test_out.wav", wav)
        wav16 = os.path.join(tmp, "out16.wav")
        resample16(wav, wav16)
        out = subprocess.run([CLI, f"{T}/{pack}.tzf", f"{T}/silero_vad.onnx", f"{T}/tinylid.bin",
                              code, wav16], capture_output=True, text=True).stdout
        fin = [l for l in out.splitlines() if l.startswith("FINISH")]
        hyp = ""
        if fin:
            try:
                for ev in json.loads(fin[-1][6:].strip()):
                    if ev.get("type") in ("commit", "replace"):
                        hyp += "".join(w.get("text", "") for w in ev.get("words", []))
            except Exception:
                pass
        c = cer(text, hyp)
        results.append((lang, text, hyp, c))
        print(f"{lang}: ref={text!r} hyp={hyp!r} CER={c:.3f}", flush=True)
    print("SUMMARY", json.dumps([{"lang": r[0], "ref": r[1], "hyp": r[2], "cer": round(r[3], 3)} for r in results],
                                ensure_ascii=False))


if __name__ == "__main__":
    main()
