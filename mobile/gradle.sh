#!/usr/bin/env bash
# Runs Gradle for the mobile apps with every cache inside the project (.cache/):
# Gradle, Kotlin/Native toolchain, Android SDK, JVM temp files. Example:
#   ./gradle.sh :androidApp:assembleDebug          # Android APK
#   ./gradle.sh :shared:testAndroidHostTest        # shared logic tests
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(dirname "$HERE")"
C="$ROOT/.cache"
mkdir -p "$C/tmp"

export GRADLE_USER_HOME="$C/gradle"
export KONAN_DATA_DIR="$C/konan"
export ANDROID_HOME="$C/android-sdk"
export ANDROID_USER_HOME="$C/android-user"
export TMPDIR="$C/tmp"
export JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$C/tmp ${JAVA_TOOL_OPTIONS:-}"
if [[ -z "${JAVA_HOME:-}" && -d "$HOME/jdks" ]]; then
  JAVA_HOME="$(ls -d "$HOME"/jdks/jdk-21* 2>/dev/null | head -1)"; export JAVA_HOME
fi

if [[ ! -d "$ANDROID_HOME/platforms" ]]; then
  echo "Android SDK not found in $ANDROID_HOME" >&2
  echo "Install: commandlinetools into $ANDROID_HOME/cmdline-tools/latest, then" >&2
  echo "  sdkmanager --sdk_root=$ANDROID_HOME 'platforms;android-37.2' 'build-tools;36.1.0'" >&2
  exit 1
fi
[[ -f "$HERE/local.properties" ]] || echo "sdk.dir=$ANDROID_HOME" > "$HERE/local.properties"

# Android model (same network as the iPhone app), exported once with the pinned export venv
MODEL="$HERE/androidApp/src/main/assets/dinov2_small.onnx"
if [[ ! -f "$MODEL" && " $* " == *androidApp* ]]; then
  echo "Exporting DINOv2-small to ONNX…"
  "$ROOT/.venv-export/bin/python" "$ROOT/scripts/export_onnx.py" --out "$MODEL"
fi

cd "$HERE"
exec ./gradlew "$@" 2> >(grep -v "^Picked up JAVA_TOOL_OPTIONS" >&2)
