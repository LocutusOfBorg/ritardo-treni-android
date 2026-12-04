#!/usr/bin/env bash
# Build, test, install on the connected phone and copy artifacts to Download.
# Usage: ./deploy.sh [--no-test] [--no-install] [--no-aab]
set -euo pipefail

cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
export ANDROID_HOME="${ANDROID_HOME:-/home/dl.net_gcostamagna/Android/Sdk}"
ADB="$ANDROID_HOME/platform-tools/adb"
SERIAL="${ADB_SERIAL:-MRNNHYMJEIR8Z5LN}"
PACKAGE="it.ritardotreni"
DOWNLOADS="$HOME/Downloads"
PHONE_DOWNLOAD="/sdcard/Download"

RUN_TESTS=1
RUN_INSTALL=1
BUILD_AAB=1
for arg in "$@"; do
    case "$arg" in
        --no-test) RUN_TESTS=0 ;;
        --no-install) RUN_INSTALL=0 ;;
        --no-aab) BUILD_AAB=0 ;;
        *) echo "Unknown option: $arg" >&2; exit 2 ;;
    esac
done

VERSION=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts | head -n 1)
DEBUG_APK="app/build/outputs/apk/debug/app-debug.apk"
RELEASE_AAB="app/build/outputs/bundle/release/app-release.aab"
DEBUG_NAME="ritardo-treni-${VERSION}-debug.apk"

TASKS=()
if [ "$RUN_TESTS" -eq 1 ]; then TASKS+=(testDebugUnitTest); fi
TASKS+=(assembleDebug)
if [ "$BUILD_AAB" -eq 1 ]; then TASKS+=(bundleRelease); fi

echo "==> Building ${VERSION}: ./gradlew ${TASKS[*]}"
./gradlew "${TASKS[@]}" --console=plain -q

if [ "$RUN_INSTALL" -eq 1 ]; then
    echo "==> Installing on ${SERIAL}"
    "$ADB" -s "$SERIAL" install -r "$DEBUG_APK"
    "$ADB" -s "$SERIAL" shell am force-stop "$PACKAGE"
    "$ADB" -s "$SERIAL" shell monkey -p "$PACKAGE" -c android.intent.category.LAUNCHER 1 >/dev/null
fi

echo "==> Copying artifacts to ${DOWNLOADS}"
mkdir -p "$DOWNLOADS"
cp "$DEBUG_APK" "$DOWNLOADS/$DEBUG_NAME"
if [ "$BUILD_AAB" -eq 1 ]; then
    cp "$RELEASE_AAB" "$DOWNLOADS/app-release.aab"
fi

echo "==> Copying artifacts to phone ${PHONE_DOWNLOAD}"
"$ADB" -s "$SERIAL" push "$DOWNLOADS/$DEBUG_NAME" "$PHONE_DOWNLOAD/" >/dev/null
if [ "$BUILD_AAB" -eq 1 ]; then
    "$ADB" -s "$SERIAL" push "$DOWNLOADS/app-release.aab" "$PHONE_DOWNLOAD/" >/dev/null
fi

echo "==> Done: ${DEBUG_NAME}$([ "$BUILD_AAB" -eq 1 ] && echo ', app-release.aab')"
