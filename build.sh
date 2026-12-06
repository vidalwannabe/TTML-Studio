#!/bin/bash
set -e
cd "$(dirname "$0")"
T="$(cd ../android-tools && pwd)"
export JAVA_HOME="$T/jdk" ANDROID_HOME="$T/sdk"
echo "sdk.dir=$T/sdk" > local.properties

VER=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
NAME="ttml_studio_${VER}.apk"

./gradlew --no-daemon clean assembleRelease
APK="app/build/outputs/apk/release/$NAME"
mv app/build/outputs/apk/release/ttml_studio-release.apk "$APK"

D=$(ls -d /run/user/1000/gvfs/sftp:host=*/storage/emulated/0 2>/dev/null | head -1)
if [ -n "$D" ]; then
  cp "$APK" "$D/Documents/$NAME.part" && mv "$D/Documents/$NAME.part" "$D/Documents/$NAME"
  echo "APK copiado para Documents/$NAME no celular"
else
  echo "Celular não montado. APK em $(pwd)/$APK"
fi