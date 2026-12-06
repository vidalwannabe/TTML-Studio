#!/bin/bash
# Confere no celular, pelo adb, se o código de leitura de letras do APK roda no Android (padrões de
# texto do ICU, leitores de TTML, LRC, SRT, WebVTT, YRC, texto, codificações e letra embutida).
# Precisa do APK compilado (./gradlew assembleDebug) e do adb conectado. Uso: tools/device-check/run.sh [ip:porta]
set -e
cd "$(dirname "$0")"
ROOT=../..
JAVA_HOME="${JAVA_HOME:-$HOME/.local/opt/jdk-17}"
ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export PATH="$JAVA_HOME/bin:$PATH"
C="$HOME/.gradle/caches/modules-2/files-2.1"
# Mesma versão do Kotlin do app (build.gradle.kts da raiz)
K=2.4.21
STD=$(find "$C/org.jetbrains.kotlin/kotlin-stdlib/$K" -name "kotlin-stdlib-$K.jar" | head -1)
# Classes do app compiladas pelo Kotlin embutido do AGP 9 (antes: build/tmp/kotlin-classes/debug)
APPC=$ROOT/app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes
APK=$ROOT/app/build/outputs/apk/debug/ttml_studio-debug.apk
OUT="${TMPDIR:-/tmp}/ttml-device-check"; rm -rf "$OUT"; mkdir -p "$OUT"
javac -nowarn -source 8 -target 8 -cp "$ANDROID_HOME/platforms/android-34/android.jar:$APPC:$STD" -d "$OUT/classes" DevCheck.java 2>&1 | grep -v '^Note:' || true
"$ANDROID_HOME/build-tools/34.0.0/d8" --min-api 26 --output "$OUT" --lib "$ANDROID_HOME/platforms/android-34/android.jar" --classpath "$APPC" --classpath "$STD" "$OUT"/classes/DevCheck*.class 2>&1 | grep -iv warn || true
A="$ANDROID_HOME/platform-tools/adb"
D="${1:-$(timeout 10 "$A" devices | awk '$2=="device"{print $1; exit}')}"
timeout 60 "$A" -s "$D" push "$OUT/classes.dex" /data/local/tmp/devcheck.dex >/dev/null
timeout 60 "$A" -s "$D" push "$APK" /data/local/tmp/ttml-check.apk >/dev/null
timeout 120 "$A" -s "$D" shell "CLASSPATH=/data/local/tmp/devcheck.dex:/data/local/tmp/ttml-check.apk app_process /system/bin DevCheck; rm -f /data/local/tmp/devcheck.dex /data/local/tmp/ttml-check.apk"
