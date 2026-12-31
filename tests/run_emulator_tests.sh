#!/usr/bin/env bash
# End-to-end tests on an Android emulator/device (x86_64 redroid tested; Android 13).
# Installs dist/localinterp-0.1.0-x86_64.apk, pushes 16 kHz WAV fixtures and runs the
# app's deterministic autotest paths (ASR -> LanguageGate -> OPUS-MT -> Piper TTS).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

ADB="${ADB:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}/platform-tools/adb}"
SERIAL="${SERIAL:-emulator-5554}"
DEV=(-s "$SERIAL")
APK="${APK:-dist/test/localinterp-0.5.0-x86_64.apk}"
EXT=/sdcard/Android/data/com.shixiuhai.localinterp/files
TMP="$ROOT/build/emulator-test"
mkdir -p "$TMP"
PASS=0
FAIL=0

say() { echo "[emulator-test] $*"; }
check() { # name, condition (0/1), detail
  if [ "$2" = "0" ]; then PASS=$((PASS + 1)); echo "PASS $1"; else FAIL=$((FAIL + 1)); echo "FAIL $1 :: $3"; fi
}

say "install $APK"
"$ADB" "${DEV[@]}" install -r "$APK" >/dev/null
"$ADB" "${DEV[@]}" shell mkdir -p "$EXT"
"$ADB" "${DEV[@]}" shell pm grant com.shixiuhai.localinterp android.permission.RECORD_AUDIO || true

run_file_test() { # name wav pairA pairB expected_substring1 expected_substring2 [expected_substring3] [lock]
  local name="$1" wav="$2" pa="$3" pb="$4" exp1="$5" exp2="$6" exp3="${7:-}" lock="${8:-}"
  "$ADB" "${DEV[@]}" push "tests/fixtures/$wav" "$EXT/test_input.wav" >/dev/null
  "$ADB" "${DEV[@]}" shell rm -f "$EXT/file_test.log" "$EXT/file_test_out.wav"
  "$ADB" "${DEV[@]}" shell am force-stop com.shixiuhai.localinterp
  "$ADB" "${DEV[@]}" logcat -c || true
  local lockarg=""
  if [ -n "$lock" ]; then lockarg="--es lock $lock"; fi
  "$ADB" "${DEV[@]}" shell "am start -n com.shixiuhai.localinterp/.MainActivity --es autotest file --es pairA $pa --es pairB $pb --es wav $EXT/test_input.wav $lockarg" >/dev/null
  local i
  for i in $(seq 1 180); do
    if [ "$("$ADB" "${DEV[@]}" shell "[ -f $EXT/file_test.log ] && echo yes" | tr -d '\r')" = "yes" ]; then break; fi
    sleep 1
  done
  "$ADB" "${DEV[@]}" pull "$EXT/file_test.log" "$TMP/${name}.log" >/dev/null 2>&1 || true
  local log; log="$(cat "$TMP/${name}.log" 2>/dev/null || true)"
  echo "---- $name ----"; echo "$log"
  local ok=0
  echo "$log" | grep -qF "$exp1" || ok=1
  echo "$log" | grep -qF "$exp2" || ok=1
  if [ -n "$exp3" ]; then echo "$log" | grep -qF "$exp3" || ok=1; fi
  echo "$log" | grep -q "ttsOutSec=" || ok=1
  local out_size
  out_size="$("$ADB" "${DEV[@]}" shell "wc -c < $EXT/file_test_out.wav 2>/dev/null" | tr -d '\r' || echo 0)"
  [ "${out_size:-0}" -gt 10000 ] || ok=1
  check "$name" "$ok" "expect [$exp1] & [$exp2], out_size=$out_size"
}

run_text_test() { # name text pairA pairB src expected
  local name="$1" text="$2" pa="$3" pb="$4" src="$5" exp="$6"
  "$ADB" "${DEV[@]}" shell rm -f "$EXT/text_test.log" "$EXT/text_test_out.wav"
  "$ADB" "${DEV[@]}" shell am force-stop com.shixiuhai.localinterp
  "$ADB" "${DEV[@]}" shell "am start -n com.shixiuhai.localinterp/.MainActivity --es autotest text --es pairA $pa --es pairB $pb --es src $src --es text '$text'" >/dev/null
  local i
  for i in $(seq 1 180); do
    if [ "$("$ADB" "${DEV[@]}" shell "[ -f $EXT/text_test.log ] && echo yes" | tr -d '\r')" = "yes" ]; then break; fi
    sleep 1
  done
  "$ADB" "${DEV[@]}" pull "$EXT/text_test.log" "$TMP/${name}.log" >/dev/null 2>&1 || true
  local log; log="$(cat "$TMP/${name}.log" 2>/dev/null || true)"
  echo "---- $name ----"; echo "$log"
  local ok=0
  echo "$log" | grep -qF "$exp" || ok=1
  echo "$log" | grep -q "ttsOut=" || ok=1
  local out_size
  out_size="$("$ADB" "${DEV[@]}" shell "wc -c < $EXT/text_test_out.wav 2>/dev/null" | tr -d '\r' || echo 0)"
  [ "${out_size:-0}" -gt 10000 ] || ok=1
  check "$name" "$ok" "expect [$exp], out_size=$out_size"
}

run_ptt_test() { # name wav pairA pairB src expected_substring1 expected_substring2
  local name="$1" wav="$2" pa="$3" pb="$4" src="$5" exp1="$6" exp2="$7"
  "$ADB" "${DEV[@]}" push "tests/fixtures/$wav" "$EXT/test_input.wav" >/dev/null
  "$ADB" "${DEV[@]}" shell rm -f "$EXT/ptt_test.log" "$EXT/ptt_test_out.wav"
  "$ADB" "${DEV[@]}" shell am force-stop com.shixiuhai.localinterp
  "$ADB" "${DEV[@]}" logcat -c || true
  "$ADB" "${DEV[@]}" shell "am start -n com.shixiuhai.localinterp/.MainActivity --es autotest ptt --es pairA $pa --es pairB $pb --es src $src --es wav $EXT/test_input.wav" >/dev/null
  local i
  for i in $(seq 1 180); do
    if [ "$("$ADB" "${DEV[@]}" shell "[ -f $EXT/ptt_test.log ] && echo yes" | tr -d '\r')" = "yes" ]; then break; fi
    sleep 1
  done
  "$ADB" "${DEV[@]}" pull "$EXT/ptt_test.log" "$TMP/${name}.log" >/dev/null 2>&1 || true
  local log; log="$(cat "$TMP/${name}.log" 2>/dev/null || true)"
  echo "---- $name ----"; echo "$log"
  local ok=0
  echo "$log" | grep -qF "$exp1" || ok=1
  echo "$log" | grep -qF "$exp2" || ok=1
  echo "$log" | grep -qF "events=recognized,translated,segment" || ok=1
  local samples
  samples="$(echo "$log" | sed -n 's/.*ttsSamples=\([0-9]*\).*/\1/p' | tail -1)"
  [ "${samples:-0}" -gt 1000 ] || ok=1
  check "$name" "$ok" "expect [$exp1] & [$exp2], events order, ttsSamples=${samples:-0}"
}

run_sequence_test() { # name wav pairA pairB expected_lang_sequence
  local name="$1" wav="$2" pa="$3" pb="$4" expect_seq="$5"
  "$ADB" "${DEV[@]}" push "tests/fixtures/$wav" "$EXT/test_input.wav" >/dev/null
  "$ADB" "${DEV[@]}" shell rm -f "$EXT/file_test.log" "$EXT/file_test_out.wav"
  "$ADB" "${DEV[@]}" shell am force-stop com.shixiuhai.localinterp
  "$ADB" "${DEV[@]}" logcat -c || true
  "$ADB" "${DEV[@]}" shell "am start -n com.shixiuhai.localinterp/.MainActivity --es autotest file --es pairA $pa --es pairB $pb --es wav $EXT/test_input.wav" >/dev/null
  local i
  for i in $(seq 1 240); do
    if [ "$("$ADB" "${DEV[@]}" shell "[ -f $EXT/file_test.log ] && echo yes" | tr -d '\r')" = "yes" ]; then break; fi
    sleep 1
  done
  "$ADB" "${DEV[@]}" pull "$EXT/file_test.log" "$TMP/${name}.log" >/dev/null 2>&1 || true
  local log; log="$(cat "$TMP/${name}.log" 2>/dev/null || true)"
  echo "---- $name ----"; echo "$log"
  local ok=0
  local seq; seq="$(echo "$log" | grep '^lang=' | sed 's/^lang=//' | paste -sd, -)"
  echo "$log" | grep -qF "segments=4" || ok=1
  [ "$seq" = "$expect_seq" ] || ok=1
  echo "$log" | grep -q "ttsOutSec=" || ok=1
  check "$name" "$ok" "expect seq [$expect_seq], got [$seq]"
}

run_no_segment_test() { # name wav pairA pairB  (noise-only / silence -> must not emit a segment)
  local name="$1" wav="$2" pa="$3" pb="$4"
  "$ADB" "${DEV[@]}" push "tests/fixtures/$wav" "$EXT/test_input.wav" >/dev/null
  "$ADB" "${DEV[@]}" shell rm -f "$EXT/file_test.log" "$EXT/file_test_out.wav"
  "$ADB" "${DEV[@]}" shell am force-stop com.shixiuhai.localinterp
  "$ADB" "${DEV[@]}" shell "am start -n com.shixiuhai.localinterp/.MainActivity --es autotest file --es pairA $pa --es pairB $pb --es wav $EXT/test_input.wav" >/dev/null
  local i
  for i in $(seq 1 120); do
    if [ "$("$ADB" "${DEV[@]}" shell "[ -f $EXT/file_test.log ] && echo yes" | tr -d '\r')" = "yes" ]; then break; fi
    sleep 1
  done
  "$ADB" "${DEV[@]}" pull "$EXT/file_test.log" "$TMP/${name}.log" >/dev/null 2>&1 || true
  local log; log="$(cat "$TMP/${name}.log" 2>/dev/null || true)"
  echo "---- $name ----"; echo "$log"
  local ok=0
  echo "$log" | grep -qF "segments=0" || ok=1
  if echo "$log" | grep -q '^lang='; then ok=1; fi
  check "$name" "$ok" "expect segments=0 and no lang="
}

run_file_test "zh_to_en" "test_zh_16k.wav" "zh" "en" "lang=zh->en" "source=今天天气很好，我们出去走走吧。"
run_file_test "en_to_zh" "test_en_16k.wav" "zh" "en" "lang=en->zh" "source=Hello, how are you today?"
run_file_test "mixed_auto_switch" "test_zh_en_mix_16k.wav" "zh" "en" "segments=2" "lang=zh->en" "lang=en->zh"
run_file_test "en_zh_auto_switch" "test_en_zh_mix_16k.wav" "zh" "en" "segments=2" "lang=en->zh" "lang=zh->en"
run_file_test "short_b_after_a" "test_zh_short_en_16k.wav" "zh" "en" "segments=2" "lang=zh->en" "lang=en->zh"
run_file_test "noisy_two_turns" "test_zh_noisy_zh_en_16k.wav" "zh" "en" "segments=2" "lang=en->zh"
run_file_test "wrong_gate_zh_as_en" "test_zh_16k.wav" "zh" "en" "lang=zh->en" "source=今天天气很好，我们出去走走吧。" "" "en"
run_file_test "wrong_gate_en_as_zh" "test_en_16k.wav" "zh" "en" "lang=en->zh" "source=Hello, how are you today?" "" "zh"
run_sequence_test "four_turns_zh_en" "test_zh_en_zh_en_16k.wav" "zh" "en" "zh->en,en->zh,zh->en,en->zh"
run_file_test "zh_noisy10" "test_zh_noisy10_16k.wav" "zh" "en" "lang=zh->en" "source=今天天气很好"
run_file_test "en_noisy10" "test_en_noisy10_16k.wav" "zh" "en" "lang=en->zh" "source=Hello, how are you"
run_no_segment_test "noise_only_silence" "test_noise_only_5s_16k.wav" "zh" "en"
run_ptt_test "ptt_en_to_zh" "test_en_16k.wav" "zh" "en" "en" "src=en tgt=zh" "trans=你好"
run_ptt_test "ptt_zh_to_en" "test_zh_16k.wav" "zh" "en" "zh" "src=zh tgt=en" "trans=It's a nice day"
run_ptt_test "ptt_zh_to_uz" "test_zh_16k.wav" "zh" "uz" "zh" "src=zh tgt=uz" "trans=Bu juda yaxshi kun"
run_ptt_test "ptt_uz_to_zh" "test_uz_16k.wav" "zh" "uz" "uz" "src=uz tgt=zh" "trans=你好"
run_file_test "zh_to_uz" "test_zh_16k.wav" "zh" "uz" "lang=zh->uz" "source=今天天气很好，我们出去走走吧。" "translation=Bu juda yaxshi kun"
run_file_test "uz_to_zh" "test_uz_16k.wav" "zh" "uz" "lang=uz->zh" "source=Salom, qalaysiz?" "translation=你好"
run_text_test "text_en_to_zh" "Where is the nearest hospital?" "zh" "en" "en" "最近的医院"
run_text_test "text_zh_to_en" "请问最近的地铁站在哪里？" "zh" "en" "zh" "subway station"
run_text_test "text_zh_to_uz" "今天天气很好，我们出去走走吧。" "zh" "uz" "zh" "yaxshi kun"
run_text_test "text_en_to_uz" "Where is the train station?" "en" "uz" "en" "Temir yo'l"
run_text_test "text_uz_to_zh" "Salom, qalaysiz?" "zh" "uz" "uz" "你好"
run_text_test "text_en_to_ru" "Hello, how are you today?" "en" "ru" "en" "как дела"
run_text_test "text_en_to_ja" "Hello, how are you today?" "en" "ja" "en" "こんにちは"
run_text_test "text_en_to_de" "Where is the train station?" "en" "de" "en" "Bahnhof"
run_text_test "text_en_to_es" "Where is the nearest hospital?" "en" "es" "en" "hospital"
run_text_test "text_en_to_fr" "Where is the nearest hospital?" "en" "fr" "en" "hôpital"

echo "SUMMARY pass=$PASS fail=$FAIL"
[ "$FAIL" = "0" ]
