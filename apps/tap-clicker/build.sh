#!/usr/bin/env bash
# Builds TapClicker.apk straight from the Android SDK tools: no Gradle, no libraries.
#
#   ANDROID_HOME=/path/to/android-sdk ./build.sh
#
# Needs: JDK 17+, and in the SDK: build-tools;35.0.0 and platforms;android-35.
# Signs with $KEYSTORE (default ~/.android/tapclicker.jks, created on first run).
# Keep that file: a new key means uninstalling the old app before installing a new build.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:?set ANDROID_HOME to your Android SDK}"
BT="$SDK/build-tools/35.0.0"
JAR="$SDK/platforms/android-35/android.jar"
KEYSTORE="${KEYSTORE:-$HOME/.android/tapclicker.jks}"
OUT=build

rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex"

# 1. resources + manifest
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -o "$OUT/base.apk" \
    --min-sdk-version 24 --target-sdk-version 35 --version-code 1 --version-name 1.0 \
    "$OUT/res.zip"

# 2. Java -> .class -> classes.dex
javac -source 8 -target 8 -bootclasspath "$JAR" -Xlint:-options -nowarn \
    -d "$OUT/classes" $(find src -name '*.java')
"$BT/d8" --release --min-api 24 --lib "$JAR" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
(cd "$OUT/dex" && zip -q ../base.apk classes.dex)

# 3. align + sign
"$BT/zipalign" -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"
if [ ! -f "$KEYSTORE" ]; then
    mkdir -p "$(dirname "$KEYSTORE")"
    keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
        -alias tapclicker -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=TapClicker" >/dev/null
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
    --out TapClicker.apk "$OUT/aligned.apk"
rm -f TapClicker.apk.idsig

ls -l TapClicker.apk
