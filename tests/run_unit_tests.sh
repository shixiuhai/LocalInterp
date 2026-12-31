#!/usr/bin/env bash
# Host-side unit tests for pure-Java logic (LanguageGate, Tokenizer).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
if [ -z "${JAVA_HOME:-}" ]; then
  for j in "$HOME/java/jdk-17.0.2" /usr/local/java/jdk-17.0.2 /usr/lib/jvm/java-17-openjdk-amd64; do
    if [ -x "$j/bin/javac" ]; then JAVA_HOME="$j"; break; fi
  done
fi
JDK="${JAVA_HOME:?set JAVA_HOME to a JDK 17}"
OUT=build/testclasses
mkdir -p "$OUT"
"$JDK/bin/javac" -encoding UTF-8 -d "$OUT" \
  app/src/main/java/com/shixiuhai/localinterp/core/LanguageGate.java \
  app/src/main/java/com/shixiuhai/localinterp/core/Langs.java \
  app/src/main/java/com/shixiuhai/localinterp/core/ScriptCheck.java \
  app/src/main/java/com/shixiuhai/localinterp/core/LangArbiter.java \
  app/src/main/java/com/shixiuhai/localinterp/mt/Tokenizer.java \
  tests/java/LanguageGateTest.java tests/java/ScriptCheckTest.java tests/java/LangArbiterTest.java tests/java/TokenizerTest.java
"$JDK/bin/java" -cp "$OUT" LanguageGateTest
"$JDK/bin/java" -cp "$OUT" ScriptCheckTest
"$JDK/bin/java" -cp "$OUT" LangArbiterTest
"$JDK/bin/java" -cp "$OUT" TokenizerTest "$ROOT/models/opus"
