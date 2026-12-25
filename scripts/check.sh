#!/bin/sh
# Use the same checks locally and on a CI runner. No release keys required.
set -eu
cd "$(dirname "$0")/.."

sdk_root=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ "$(uname -s)" = Darwin ] && [ "$(uname -m)" = arm64 ] &&
    [ -n "$sdk_root" ] && [ -x "$sdk_root/build-tools/35.0.0/aapt2" ]; then
    set -- "-Pandroid.aapt2FromMavenOverride=$sdk_root/build-tools/35.0.0/aapt2" "$@"
fi

exec ./gradlew "$@" :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
