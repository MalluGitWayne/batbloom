#!/usr/bin/env bash
# Publishes a Batbloom release to GitHub: unit tests and lint, UI tests on the emulator you name, then the signed APK
# attached to a release. The app's Settings > Updates then offers it on the phone.
#   EMULATOR=emulator-5554 ./release.sh "What changed in this version"   ("adb devices" lists the running ones)
#   SKIP_UI_TESTS=1 ./release.sh "..."   to publish without the UI tests
# Bump versionCode and versionName in app/build.gradle.kts first, and merge and push everything to main: only what is
# on GitHub's main can be published, so a release always matches its source.
set -euo pipefail
cd "$(dirname "$0")"
VERSION=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
NOTES=${1:-"Batbloom $VERSION"}
stop() { echo "STOPPED, nothing was published: $1" >&2; exit 1; }

# Without the key nothing below makes sense: ask first.
./gradlew --no-daemon -q checkReleaseKey || stop "the signing key wasn't found (see the message above)."

# What goes out must be what's on GitHub's main, under a version nobody has yet.
[ "$(git branch --show-current)" = main ] || stop "you're not on main."
[ -z "$(git status --porcelain)" ] || stop "there are changes that aren't committed."
git fetch --quiet --tags origin main || stop "GitHub can't be reached."
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || stop "main isn't the same as on GitHub: push or pull first."
code() { grep -oP 'versionCode = \K[0-9]+' || true; }
[ -z "$(git ls-remote --tags origin "refs/tags/v$VERSION")" ] || stop "version $VERSION is already published: raise versionName."
LAST=$(git tag -l 'v*' --sort=-v:refname | head -1)
if [ -n "$LAST" ]; then
  NEW_CODE=$(code < app/build.gradle.kts); OLD_CODE=$(git show "$LAST:app/build.gradle.kts" | code)
  [ "${NEW_CODE:-0}" -gt "${OLD_CODE:-0}" ] || stop "versionCode is $NEW_CODE and $LAST has $OLD_CODE: raise it, or phones won't take the update."
fi

# UI tests reinstall the debug app, which wipes its data, so they only ever run on the emulator you name: never on a
# phone, and not on one something else is using.
ADB="${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}/platform-tools/adb"
SERIAL=${EMULATOR:-}
if [ "${SKIP_UI_TESTS:-0}" != "1" ]; then
  [ -n "$SERIAL" ] || stop "say which emulator runs the UI tests (EMULATOR=emulator-5554 ./release.sh ...), or skip them with SKIP_UI_TESTS=1."
  [[ "$SERIAL" == emulator-* ]] || stop "$SERIAL isn't an emulator."
  "$ADB" devices 2>/dev/null | tr -d '\r' | grep -q "^$SERIAL[[:space:]]*device$" || stop "$SERIAL isn't running."
fi

./gradlew --no-daemon testDebugUnitTest lintDebug

if [ "${SKIP_UI_TESTS:-0}" != "1" ]; then
  echo "Running UI tests on $SERIAL"
  "$ADB" -s "$SERIAL" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
  "$ADB" -s "$SERIAL" shell wm dismiss-keyguard >/dev/null 2>&1 || true
  ANDROID_SERIAL="$SERIAL" ./gradlew --no-daemon connectedDebugAndroidTest
else
  echo "WARNING: SKIP_UI_TESTS=1, so the UI tests were NOT run for this release."
fi

APK=app/build/outputs/apk/release/app-release.apk
rm -f "$APK" # never an old one
./gradlew --no-daemon assembleRelease
[ -f "$APK" ] || stop "no signed APK was built."
# Last look at what goes out: signed, and not with the test key every Android developer has.
APKSIGNER=$(ls -d "${ANDROID_HOME:-$LOCALAPPDATA/Android/Sdk}"/build-tools/*/apksigner* 2>/dev/null | sort -V | tail -1)
[ -n "$APKSIGNER" ] || stop "apksigner (Android SDK build-tools) wasn't found, so the APK's signature can't be checked."
SIGNER=$("$APKSIGNER" verify --print-certs "$APK" 2>/dev/null) || stop "the APK isn't signed."
if grep -q "CN=Android Debug" <<< "$SIGNER"; then stop "the APK is signed with the test key."; fi
cp "$APK" "Batbloom-$VERSION.apk"
gh release create "v$VERSION" "Batbloom-$VERSION.apk" --repo MalluGitWayne/batbloom --target "$(git rev-parse HEAD)" --title "Batbloom $VERSION" --notes "$NOTES"
# The APK now lives on GitHub: no copy is kept here (they added up to 147 MB).
rm -f "Batbloom-$VERSION.apk"
echo "Published v$VERSION"
