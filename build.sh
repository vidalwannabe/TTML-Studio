#!/bin/bash
# Compila o APK e copia para Documents no celular (montado pelo GSConnect).
# As ferramentas ficam em ../android-tools (JDK 17, Android SDK 34, Gradle 8.7).
set -e
cd "$(dirname "$0")"
T="$(cd ../android-tools && pwd)"
export JAVA_HOME="$T/jdk" ANDROID_HOME="$T/sdk"
echo "sdk.dir=$T/sdk" > local.properties
./gradlew clean assembleRelease
APK=app/build/outputs/apk/release/app-release.apk
D=$(ls -d /run/user/1000/gvfs/sftp:host=*/storage/emulated/0 2>/dev/null | head -1)
if [ -n "$D" ]; then
  cp "$APK" "$D/Documents/TtmlDownloader.apk.part" && mv "$D/Documents/TtmlDownloader.apk.part" "$D/Documents/TtmlDownloader.apk"
  echo "APK copiado para Documents/TtmlDownloader.apk no celular"
else
  echo "Celular não montado. APK em $(pwd)/$APK"
fi
