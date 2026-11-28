#!/bin/bash
# Builds tv-home.apk with the plain Android build tools (no Gradle). Usage: ./build.sh
# Needs: a JDK (javac/keytool), python3, Android SDK (platform android-28 + build-tools).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1)"
AJ="$SDK/platforms/android-28/android.jar"
[ -x "$BT/aapt2" ] || { echo "build-tools not found under $SDK — set ANDROID_SDK_ROOT"; exit 1; }
[ -f "$AJ" ] || { echo "android-28 platform not found ($AJ) — install platform android-28"; exit 1; }
OUT=$HERE/build
rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"
"$BT/aapt2" compile --dir "$HERE/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$AJ" --manifest "$HERE/AndroidManifest.xml" \
    -A "$HERE/assets" --java "$OUT/gen" --min-sdk-version 28 --target-sdk-version 28 "$OUT/res.zip"
javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath "$AJ" -d "$OUT/classes" \
    $(find "$HERE/src" "$OUT/gen" -name '*.java')
python3 "$HERE/tools/strip_methodparams.py" "$OUT/classes"
"$BT/d8" --min-api 28 --release --lib "$AJ" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
(cd "$OUT/dex" && zip -q -j "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
KS="$HERE/keystore/app.jks"
if [ ! -f "$KS" ]; then
  mkdir -p "$HERE/keystore"
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android -alias home \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=TV Home" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --ks-key-alias home \
    --out "$HERE/tv-home.apk" "$OUT/aligned.apk"
"$BT/aapt2" dump badging "$HERE/tv-home.apk" | head -1
echo "Built $HERE/tv-home.apk"
