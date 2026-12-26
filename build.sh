#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
RUN_TESTS=false
if [ "${1:-}" = "--test" ]; then
  RUN_TESTS=true
fi

# Locate Android SDK
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
if [ ! -d "$SDK" ]; then
  echo "ERROR: Android SDK not found at $SDK (set ANDROID_SDK_ROOT or ANDROID_HOME)." >&2
  exit 1
fi

BT="$(find "$SDK/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
PLATFORM_DIR="$(find "$SDK/platforms" -mindepth 1 -maxdepth 1 -type d -name 'android-*' | sort -V | tail -n 1)"
PLATFORM="$PLATFORM_DIR/android.jar"

if [ -z "$BT" ] || [ ! -f "$PLATFORM" ]; then
  echo "ERROR: Missing build-tools or android.jar under $SDK." >&2
  exit 1
fi

BUILD="$ROOT/build"
GEN="$BUILD/gen"
OBJ="$BUILD/obj"
DEX="$BUILD/dex"
TEST_OBJ="$BUILD/test"

KEYSTORE="${KEYSTORE_PATH:-$ROOT/keystore.jks}"
KEY_ALIAS="${KEY_ALIAS:-aetherdeck}"
KEYSTORE_PASS="${KEYSTORE_PASS:-aetherdeck123}"
KEY_PASS="${KEY_PASS:-$KEYSTORE_PASS}"

rm -rf "$BUILD"
mkdir -p "$GEN" "$OBJ" "$DEX" "$TEST_OBJ"

if [ "$RUN_TESTS" = true ]; then
  echo "0) Running unit tests..."
  javac -source 8 -target 8 \
    -encoding UTF-8 \
    -Xlint:-options \
    -d "$TEST_OBJ" \
    "$ROOT/src/com/aetherdeck/launcher/LocalAdbClient.java" \
    "$ROOT/test/LocalAdbClientTest.java"
  java -cp "$TEST_OBJ" com.aetherdeck.launcher.LocalAdbClientTest
fi

echo "1) Compiling resources with aapt2 ($BT)..."
"$BT/aapt2" compile --dir "$ROOT/res" -o "$BUILD/res_compiled.zip"

echo "2) Linking resources and generating R.java..."
"$BT/aapt2" link \
  -o "$BUILD/unsigned.apk" \
  -I "$PLATFORM" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$GEN" \
  "$BUILD/res_compiled.zip" \
  --auto-add-overlay

echo "3) Compiling Java sources..."
mapfile -t JAVA_FILES < <(find "$ROOT/src" "$GEN" -name '*.java' | sort)
javac -source 8 -target 8 \
  -bootclasspath "$PLATFORM" \
  -encoding UTF-8 \
  -Xlint:-options \
  -d "$OBJ" \
  "${JAVA_FILES[@]}"

echo "4) Converting classes to DEX with d8..."
mapfile -t CLASS_FILES < <(find "$OBJ" -name '*.class' | sort)
"$BT/d8" --min-api 28 --lib "$PLATFORM" --output "$DEX" "${CLASS_FILES[@]}"

echo "5) Packaging classes.dex into APK..."
jar -uf "$BUILD/unsigned.apk" -C "$DEX" classes.dex

echo "6) Aligning APK..."
"$BT/zipalign" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  echo "7) Generating local signing keystore..."
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -alias "$KEY_ALIAS" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -storepass "$KEYSTORE_PASS" \
    -keypass "$KEY_PASS" \
    -dname "CN=AetherDeck, O=OpenSource, C=US" >/dev/null 2>&1
fi

echo "8) Signing APK..."
"$BT/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$KEYSTORE_PASS" \
  --key-pass "pass:$KEY_PASS" \
  --out "$BUILD/AetherDeck.apk" \
  "$BUILD/aligned.apk"

"$BT/apksigner" verify "$BUILD/AetherDeck.apk"
ls -lh "$BUILD/AetherDeck.apk"
