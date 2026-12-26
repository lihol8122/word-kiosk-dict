#!/usr/bin/env bash
set -euo pipefail

SDK_DIR="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="$SDK_DIR/build-tools/35.0.0"
PLATFORM_JAR="$SDK_DIR/platforms/android-34/android.jar"

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
APP_MAIN="$ROOT_DIR/app/src/main"
BUILD_DIR="$ROOT_DIR/build_direct"
GEN_DIR="$BUILD_DIR/gen"
OBJ_DIR="$BUILD_DIR/obj"
DEX_DIR="$BUILD_DIR/dex"
RES_DIR="$BUILD_DIR/res_compiled"
OUT_DIR="$ROOT_DIR/dist"

rm -rf "$BUILD_DIR" "$OUT_DIR"
mkdir -p "$GEN_DIR" "$OBJ_DIR" "$DEX_DIR" "$RES_DIR" "$OUT_DIR"

echo "[1/6] Compiling resources with aapt2..."
"$BUILD_TOOLS/aapt2" compile --dir "$APP_MAIN/res" -o "$RES_DIR/resources.zip"

echo "[2/6] Linking resources and generating R.java..."
"$BUILD_TOOLS/aapt2" link \
  -o "$BUILD_DIR/unsigned.apk" \
  -I "$PLATFORM_JAR" \
  --manifest "$APP_MAIN/AndroidManifest.xml" \
  --java "$GEN_DIR" \
  --min-sdk-version 23 \
  --target-sdk-version 34 \
  --version-code 1 \
  --version-name "1.0.0" \
  "$RES_DIR/resources.zip"

echo "[3/6] Compiling Java sources..."
find "$APP_MAIN/java" "$GEN_DIR" -name "*.java" > "$BUILD_DIR/sources.list"
javac \
  --release 8 \
  -classpath "$PLATFORM_JAR" \
  -d "$OBJ_DIR" \
  @"$BUILD_DIR/sources.list"

echo "[4/6] Converting bytecode to DEX with d8..."
CLASS_FILES=$(find "$OBJ_DIR" -name "*.class")
"$BUILD_TOOLS/d8" \
  --min-api 23 \
  --lib "$PLATFORM_JAR" \
  --output "$DEX_DIR" \
  $CLASS_FILES

echo "[5/6] Packaging classes.dex and aligning APK..."
cp "$BUILD_DIR/unsigned.apk" "$BUILD_DIR/unaligned.apk"
(cd "$DEX_DIR" && zip -q -u "$BUILD_DIR/unaligned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

echo "[6/6] Signing APK..."
KEYSTORE_DIR="$ROOT_DIR/signing"
mkdir -p "$KEYSTORE_DIR"
KEYSTORE="$KEYSTORE_DIR/wordkiosk.keystore"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair \
    -keystore "$KEYSTORE" \
    -storepass android \
    -keypass android \
    -alias wordkiosk \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=WordKiosk, OU=Study, O=WordKiosk, L=Seoul, C=KR" >/dev/null 2>&1
fi

FINAL_APK="$OUT_DIR/WordKiosk-v1.0.0.apk"
"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --ks-key-alias wordkiosk \
  --out "$FINAL_APK" \
  "$BUILD_DIR/aligned.apk"

"$BUILD_TOOLS/apksigner" verify --verbose "$FINAL_APK" | head -n 10
ls -lh "$FINAL_APK"
echo "SUCCESS: $FINAL_APK"
