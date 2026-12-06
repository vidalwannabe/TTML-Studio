#!/bin/bash
# Testa no computador as partes do app que não dependem do Android, com o próprio código do app.
# Uso: tools/pc-tests/run.sh [--online] [--corpus]
#   --online  também faz pedidos reais ao LRCLIB e à busca do lrc.red
#   --corpus  também roda nos arquivos reais da biblioteca, se as pastas existirem (veja Tests.kt)
set -e
cd "$(dirname "$0")"
APP=../../app/src/main/java/com/vidal/ttmldownloader
T="$(cd ../../../android-tools && pwd)"
C="$HOME/.gradle/caches/modules-2/files-2.1"
jar() { find "$C/$1" -name "$2" ! -name '*sources*' | sort | tail -1; }
# Mesma versão do Kotlin do app (build.gradle.kts da raiz); o Gradle baixa estes jars ao compilar
K=2.4.21
STD=$(jar org.jetbrains.kotlin/kotlin-stdlib/$K "kotlin-stdlib-$K.jar")
GSON=$(jar com.google.code.gson/gson 'gson-*.jar')
COMPILER=$(find "$C/org.jetbrains.kotlin/kotlin-compiler-embeddable/$K" "$C/org.jetbrains.kotlin/kotlin-script-runtime/$K" \
  "$C/org.jetbrains.kotlin/kotlin-daemon-embeddable/$K" "$C/org.jetbrains.kotlin/kotlin-reflect/1.6.10" \
  "$C/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.8.0" \
  "$C/org.jetbrains.intellij.deps/trove4j" "$C/org.jetbrains/annotations/13.0" -name '*.jar' ! -name '*sources*' | tr '\n' :)
[ -n "$STD" ] && [ -n "$GSON" ] || { echo "Faltam jars no cache do Gradle: compile o app uma vez com ./gradlew assembleDebug"; exit 1; }
OUT="${TMPDIR:-/tmp}/ttml-pc-tests"; rm -rf "$OUT"; mkdir -p "$OUT"
# Só os arquivos do app que não usam o Android
FILES="$APP/util/RegexScan.kt $APP/lyrics/TtmlStandard.kt $APP/lyrics/Sync.kt $APP/lyrics/TtmlInfo.kt $APP/lyrics/LrcInfo.kt $APP/lyrics/Censor.kt $APP/lyrics/LyricsFormat.kt $APP/lyrics/Uncensor.kt $APP/lyrics/WordLrc.kt $APP/scan/Tags.kt $APP/net/Lrclib.kt $APP/net/LrcRedSearch.kt $APP/net/ItunesSearch.kt $APP/net/ZarzLyrics.kt $APP/download/Decision.kt $APP/lyrics/LyricsTimeline.kt $APP/lyrics/LyricsText.kt $APP/lyrics/TtmlPrep.kt $APP/scan/EmbeddedLyrics.kt $APP/lyrics/LyricsShift.kt $APP/lyrics/LyricsVoiceEdit.kt $APP/lyrics/AppMark.kt $APP/lyrics/LyricsConvert.kt $APP/lyrics/LyricsMerge.kt $APP/net/Net.kt"
"$T/jdk/bin/java" -cp "$COMPILER$STD" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -cp "$STD:$GSON" -d "$OUT" \
  $FILES shim/org/json/Json.kt src/*.kt 2>&1 | grep -v '^warning' || true
"$T/jdk/bin/java" -cp "$OUT:$STD:$GSON" TestsKt "$@"
