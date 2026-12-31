#!/usr/bin/env python3
"""Deterministically extends the checked-in 16 kHz WAV fixtures.

Base fixtures: test_zh_16k.wav, test_en_16k.wav, test_uz_16k.wav ...
Generated here:
  test_zh_en_zh_en_16k.wav  - 4 turns: zh, en, zh, en (multi-turn / order)
  test_zh_noisy10_16k.wav   - Chinese sentence + white noise at 10 dB SNR
  test_en_noisy10_16k.wav   - English sentence + white noise at 10 dB SNR
  test_noise_only_5s_16k.wav- low-level room-like noise only (expect 0 segments)
Run from repo root: python3 tests/make_fixtures.py
"""
import array
import math
import random
import wave

RATE = 16000
FX = "tests/fixtures"


def read(name):
    with wave.open(f"{FX}/{name}", "rb") as w:
        assert w.getframerate() == RATE and w.getnchannels() == 1 and w.getsampwidth() == 2
        return array.array("h", w.readframes(w.getnframes()))


def write(name, samples):
    with wave.open(f"{FX}/{name}", "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(samples.astype("h").tobytes() if hasattr(samples, "astype") else samples.tobytes())


def silence(seconds):
    return array.array("h", [0] * int(RATE * seconds))


def rms(x):
    return math.sqrt(sum(v * v for v in x) / max(1, len(x)))


def noisy(samples, snr_db, seed):
    speech = [v / 32768.0 for v in samples]
    active = [v for v in speech if abs(v) > 0.01]
    sp_rms = math.sqrt(sum(v * v for v in active) / max(1, len(active)))
    noise_rms = sp_rms / (10.0 ** (snr_db / 20.0))
    rnd = random.Random(seed)
    out = array.array("h")
    for v in speech:
        n = rnd.gauss(0.0, noise_rms)
        out.append(max(-32768, min(32767, int(round((v + n) * 32768.0)))))
    return out


def main():
    zh = read("test_zh_16k.wav")
    en = read("test_en_16k.wav")
    write("test_zh_en_zh_en_16k.wav", zh + silence(1.3) + en + silence(1.3) + zh + silence(1.3) + en)
    write("test_zh_noisy10_16k.wav", noisy(zh, 10.0, 2027))
    write("test_en_noisy10_16k.wav", noisy(en, 10.0, 2028))
    rnd = random.Random(2029)
    write("test_noise_only_5s_16k.wav",
          array.array("h", [int(rnd.gauss(0, 0.003) * 32768) for _ in range(RATE * 5)]))
    print("fixtures written")


if __name__ == "__main__":
    main()
