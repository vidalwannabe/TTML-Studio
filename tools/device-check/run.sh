#!/bin/bash
# Confere no celular, pelo adb, se o código de leitura de letras do APK roda no Android (padrões de
# texto do ICU, leitores de TTML, LRC, SRT, WebVTT, YRC, texto, codificações e letra embutida).
# Precisa do APK compilado (./gradlew assembleDebug) e do adb conectado. Uso: tools/device-check/run.sh [ip:porta]
set -e
cd "$(dirname "$0")"
ROOT=../..
T="$(cd ../../../android-tools && pwd)"
export PATH="$T/jdk/bin:$PATH"
C="$HOME/.gradle/caches/modules-2/files-2.1"
STD=$(find "$C/org.jetbrains.kotlin/kotlin-stdlib/1.9.24" -name 'kotlin-stdlib-1.9.24.jar' | head -1)
APPC=$ROOT/app/build/tmp/kotlin-classes/debug
APK=$ROOT/app/build/outputs/apk/debug/app-debug.apk
OUT="${TMPDIR:-/tmp}/ttml-device-check"; rm -rf "$OUT"; mkdir -p "$OUT"
javac -nowarn -source 8 -target 8 -cp "$T/sdk/platforms/android-34/android.jar:$APPC:$STD" -d "$OUT/classes" DevCheck.java 2>&1 | grep -v '^Note:' || true
"$T/sdk/build-tools/34.0.0/d8" --min-api 26 --output "$OUT" --lib "$T/sdk/platforms/android-34/android.jar" --classpath "$APPC" --classpath "$STD" "$OUT"/classes/DevCheck*.class 2>&1 | grep -iv warn || true
A="$T/sdk/platform-tools/adb"
D="${1:-$(timeout 10 "$A" devices | awk '$2=="device"{print $1; exit}')}"
timeout 60 "$A" -s "$D" push "$OUT/classes.dex" /data/local/tmp/devcheck.dex >/dev/null
timeout 60 "$A" -s "$D" push "$APK" /data/local/tmp/ttml-check.apk >/dev/null
timeout 120 "$A" -s "$D" shell "CLASSPATH=/data/local/tmp/devcheck.dex:/data/local/tmp/ttml-check.apk app_process /system/bin DevCheck; rm -f /data/local/tmp/devcheck.dex /data/local/tmp/ttml-check.apk"
