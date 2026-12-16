#!/usr/bin/env bash
# Build manual tanpa Gradle: javac + d8 + aapt2 + zipalign + apksigner.
# Toolchain user-space di ~/workspace/tools (JDK 17, platform android-34,
# build-tools 34). Tanpa AndroidX WebKit sejak 1.9.0.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TOOLS="$HOME/workspace/tools"
export JAVA_HOME="$TOOLS/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$TOOLS/sdk/build-tools/android-14"
ANDROID_JAR="$TOOLS/sdk/platforms/android-34/android.jar"
OUT="$HERE/build"
rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/res" "$OUT/gen"

"$BT/aapt2" compile --dir "$HERE/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest "$HERE/AndroidManifest.xml" --java "$OUT/gen" -A "$HERE/assets" "$OUT/res.zip"

javac -encoding UTF-8 --release 8 -cp "$ANDROID_JAR" -d "$OUT/classes" \
  "$HERE/src/id/wannatalk/MainActivity.java" $(find "$OUT/gen" -name '*.java')

"$BT/d8" --lib "$ANDROID_JAR" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

cd "$OUT"
zip -q unsigned.apk -j dex/classes.dex
"$BT/zipalign" -f 4 unsigned.apk aligned.apk

KS="$HERE/debug.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
    -alias wanna-debug -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Wanna Debug,O=Wanna,C=ID" >/dev/null 2>&1
fi
DEST="$HOME/workspace/goals/muse-bridge-wanna-dan-muse-satunya/files/Wanna-0.13.48.apk"
mkdir -p "$(dirname "$DEST")"
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out "$DEST" aligned.apk
"$BT/apksigner" verify --verbose "$DEST"
"$BT/aapt2" dump badging "$DEST" | sed -n "1,8p"
ls -lh "$DEST"; sha256sum "$DEST"
