#!/usr/bin/env bash
# Build 音量守衛 (Safe Volume Keeper) APK without Gradle.
#
#   ANDROID_HOME=/path/to/sdk bash scripts/build.sh
#
# Optional signing overrides:
#   KEYSTORE=/path/my.jks KS_ALIAS=mykey KS_PASS=secret bash scripts/build.sh
set -euo pipefail

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
BT_VERSION="${BUILD_TOOLS_VERSION:-34.0.0}"
PLATFORM="${PLATFORM:-android-34}"
MIN_SDK="${MIN_SDK:-21}"
KS_ALIAS="${KS_ALIAS:-tvkey}"
KS_PASS="${KS_PASS:-tv123456}"
VARIANT="${VARIANT:-v3.4}"
JDK_BIN="${JDK_HOME:+$JDK_HOME/bin/}"
JAVAC="${JDK_BIN}javac"
KEYTOOL="${JDK_BIN}keytool"

if [ -z "$SDK" ]; then
  echo "ERROR: set ANDROID_HOME (or ANDROID_SDK_ROOT) to your Android SDK path." >&2
  exit 1
fi

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_DIR="$REPO_ROOT/app"
OUT="${OUT_DIR:-$REPO_ROOT/out}"
BT="$SDK/build-tools/$BT_VERSION"
ANDROID_JAR="$SDK/platforms/$PLATFORM/android.jar"

[ -d "$BT" ] || { echo "ERROR: missing build-tools: $BT" >&2; exit 1; }
[ -f "$ANDROID_JAR" ] || { echo "ERROR: missing platform: $ANDROID_JAR" >&2; exit 1; }

rm -rf "$OUT"
mkdir -p "$OUT/flat" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "== [1/6] aapt2 compile =="
"$BT/aapt2" compile --dir "$APP_DIR/res" -o "$OUT/flat"

echo "== [2/6] aapt2 link =="
mapfile -t FLATS < <(find "$OUT/flat" -name '*.flat')
"$BT/aapt2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" \
  --manifest "$APP_DIR/AndroidManifest.xml" \
  --java "$OUT/gen" --auto-add-overlay "${FLATS[@]}"

echo "== [3/6] javac =="
mapfile -t SOURCES < <(find "$OUT/gen" "$APP_DIR/src" -name '*.java')
"$JAVAC" -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$ANDROID_JAR" -classpath "$ANDROID_JAR" \
  -d "$OUT/classes" "${SOURCES[@]}" 2>&1 | grep -v -E "obsolete|deprecat|warning" || true
[ -n "$(find "$OUT/classes" -name '*.class' -print -quit)" ] || { echo "ERROR: no classes compiled" >&2; exit 1; }

echo "== [4/6] d8 =="
mapfile -t CLASSES < <(find "$OUT/classes" -name '*.class')
"$BT/d8" --lib "$ANDROID_JAR" --min-api "$MIN_SDK" --release --output "$OUT/dex" "${CLASSES[@]}"

echo "== [5/6] pack classes.dex =="
cp "$OUT/dex/classes.dex" "$OUT/classes.dex"
(cd "$OUT/dex" && zip -q "$OUT/base.apk" classes.dex)

echo "== [6/6] zipalign + sign =="
"$BT/zipalign" -f 4 "$OUT/base.apk" "$OUT/aligned.apk"

if [ -z "${KEYSTORE:-}" ]; then
  KEYSTORE="$OUT/debug.jks"
  echo "   no KEYSTORE given, generating a throwaway one at $KEYSTORE"
fi
if [ ! -f "$KEYSTORE" ]; then
  "$KEYTOOL" -genkeypair -v -keystore "$KEYSTORE" -alias "$KS_ALIAS" -keyalg RSA -keysize 2048 \
    -validity 10950 -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=TV Safe Volume, OU=Home, O=Home, L=HK, S=HK, C=HK"
fi

FINAL="$OUT/音量守衛-$VARIANT.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$FINAL" "$OUT/aligned.apk"

echo ""
echo "OK -> $FINAL"
ls -lh "$FINAL"
