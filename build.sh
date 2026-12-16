#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK_ROOT="${ANDROID_SDK_ROOT:-/usr/lib/android-sdk}"
ANDROID_JAR="$SDK_ROOT/platforms/android-23/android.jar"
BUILD_TOOLS="$SDK_ROOT/build-tools/29.0.3"
R8_JAR="${R8_JAR:-/tmp/shupage-build-tools/r8-8.3.37.jar}"
BUILD_DIR="$ROOT/build"
GEN_DIR="$BUILD_DIR/gen"
CLASS_DIR="$BUILD_DIR/classes"
DEX_DIR="$BUILD_DIR/dex"
UNSIGNED_APK="$BUILD_DIR/ShuPage-unsigned.apk"
ALIGNED_APK="$BUILD_DIR/ShuPage-aligned.apk"
SIGNED_APK="$BUILD_DIR/ShuPage.apk"

for tool in "$BUILD_TOOLS/aapt" "$BUILD_TOOLS/zipalign" "$BUILD_TOOLS/apksigner" javac java jar keytool; do
    if [[ "$tool" == */* ]]; then
        [[ -x "$tool" ]] || { echo "Missing tool: $tool" >&2; exit 1; }
    else
        command -v "$tool" >/dev/null || { echo "Missing tool: $tool" >&2; exit 1; }
    fi
done
[[ -f "$ANDROID_JAR" ]] || { echo "Missing Android API 23: $ANDROID_JAR" >&2; exit 1; }
if [[ ! -f "$R8_JAR" ]]; then
    command -v curl >/dev/null || { echo "Missing curl (needed only to fetch R8): $R8_JAR" >&2; exit 1; }
    mkdir -p "$(dirname "$R8_JAR")"
    curl -fL "https://dl.google.com/dl/android/maven2/com/android/tools/r8/8.3.37/r8-8.3.37.jar" -o "$R8_JAR"
fi

rm -rf "$GEN_DIR" "$CLASS_DIR" "$DEX_DIR"
mkdir -p "$GEN_DIR" "$CLASS_DIR" "$DEX_DIR"

"$BUILD_TOOLS/aapt" package -f -m \
    -J "$GEN_DIR" \
    -M "$ROOT/app/src/main/AndroidManifest.xml" \
    -S "$ROOT/app/src/main/res" \
    -I "$ANDROID_JAR" \
    --min-sdk-version 23 \
    --target-sdk-version 28 \
    --version-code 8 \
    --version-name 1.7 \
    -F "$UNSIGNED_APK"

shopt -s globstar nullglob
JAVA_SOURCES=("$ROOT"/app/src/main/java/**/*.java "$GEN_DIR"/**/*.java)
[[ ${#JAVA_SOURCES[@]} -gt 0 ]] || { echo "No Java sources found" >&2; exit 1; }
javac --release 8 -encoding UTF-8 -classpath "$ANDROID_JAR" \
    -d "$CLASS_DIR" "${JAVA_SOURCES[@]}"
jar --create --file "$BUILD_DIR/classes.jar" -C "$CLASS_DIR" .
java -cp "$R8_JAR" com.android.tools.r8.D8 \
    --lib "$ANDROID_JAR" \
    --min-api 23 \
    --output "$DEX_DIR" \
    "$BUILD_DIR/classes.jar"

for dex in "$DEX_DIR"/classes*.dex; do
    [[ -f "$dex" ]] || continue
    jar --update --file "$UNSIGNED_APK" -C "$DEX_DIR" "$(basename "$dex")"
done
"$BUILD_TOOLS/zipalign" -f 4 "$UNSIGNED_APK" "$ALIGNED_APK"

KEYSTORE="$BUILD_DIR/shupage.keystore"
if [[ ! -f "$KEYSTORE" ]]; then
    keytool -genkeypair -noprompt \
        -keystore "$KEYSTORE" \
        -storepass shupage-local \
        -keypass shupage-local \
        -alias shupage \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=ShuPage, OU=Local Build, O=ShuPage, C=CN"
fi
"$BUILD_TOOLS/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-key-alias shupage \
    --ks-pass pass:shupage-local \
    --key-pass pass:shupage-local \
    --out "$SIGNED_APK" \
    "$ALIGNED_APK"
"$BUILD_TOOLS/apksigner" verify --verbose "$SIGNED_APK"
"$BUILD_TOOLS/aapt" dump badging "$SIGNED_APK" | sed -n '1,3p'

DELIVERY_DIR="${SHUPAGE_DELIVERY_DIR:-}"
if [[ -z "$DELIVERY_DIR" && -d "/sdcard/Download/DSH-Go" ]]; then
    DELIVERY_DIR="/sdcard/Download/DSH-Go/ShuPage"
fi
if [[ -n "$DELIVERY_DIR" ]]; then
    mkdir -p "$DELIVERY_DIR"
    cp "$SIGNED_APK" "$DELIVERY_DIR/ShuPage.apk"
    echo "APK: $DELIVERY_DIR/ShuPage.apk"
else
    echo "APK: $SIGNED_APK"
fi
