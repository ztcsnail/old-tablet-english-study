#!/usr/bin/env bash
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
BUILD_DIR=$(mktemp -d "${TMPDIR:-/tmp}/englishstudy-build.XXXXXX")
mkdir -p "$BUILD_DIR/obj" "$BUILD_DIR/gen" "$BUILD_DIR/dex" "$BUILD_DIR/out"

JAVA_HOME="${HOME}/.local/opt/jdk17/Contents/Home"
SDK="${HOME}/.local/opt/android-sdk"
BT="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-28/android.jar"
KEYSTORE="$HOME/.local/opt/englishstudy-debug.keystore"

export PATH="$JAVA_HOME/bin:$PATH"

if [ ! -f "$KEYSTORE" ]; then
  keytool -genkey -v -keystore "$KEYSTORE" -storepass android -alias debugkey \
    -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=EnglishStudy,O=Home,C=CN" >/dev/null 2>&1
fi

"$BT/aapt2" link \
  -I "$ANDROID_JAR" \
  --manifest "$APP_DIR/AndroidManifest.xml" \
  -o "$BUILD_DIR/unsigned.apk" \
  --java "$BUILD_DIR/gen"

cp -R "$APP_DIR/src" "$BUILD_DIR/src"
find "$BUILD_DIR/src" -name "*.java" > "$BUILD_DIR/sources.txt"
"$JAVA_HOME/bin/javac" \
  --release 8 \
  -classpath "$ANDROID_JAR" \
  -d "$BUILD_DIR/obj" \
  @"$BUILD_DIR/sources.txt"

"$BT/d8" \
  --lib "$ANDROID_JAR" \
  --min-api 26 \
  --output "$BUILD_DIR/dex" \
  $(find "$BUILD_DIR/obj" -name "*.class")

cp "$BUILD_DIR/unsigned.apk" "$BUILD_DIR/with_dex.apk"
(cd "$BUILD_DIR/dex" && zip -q -u "$BUILD_DIR/with_dex.apk" classes.dex)

"$BT/zipalign" -f 4 "$BUILD_DIR/with_dex.apk" "$BUILD_DIR/aligned.apk"
"$BT/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --out "$APP_DIR/english-study-v1.1.apk" \
  "$BUILD_DIR/aligned.apk"

ls -lh "$APP_DIR/english-study-v1.1.apk"
echo "BUILD_SUCCESS"
