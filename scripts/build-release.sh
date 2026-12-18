#!/usr/bin/env bash

# Builds the release APK and signs it with the Hush release key.
#
# HUSH_SIGNING_DIR (default: ~/.config/hush-signing) holds three files:
#   release.jks      the keystore with the key "hush"
#   release.pass     the password of the keystore
#   release.lineage  the proof that the release key replaces the key of Hush 1.6.0 and earlier
#
# An APK without the lineage does not install as an update over Hush 1.6.0 and earlier.

set -euo pipefail

cd "$(dirname "$0")/.."

SIGNING_DIR=${HUSH_SIGNING_DIR:-$HOME/.config/hush-signing}
BUILD_TOOLS=$(find "${ANDROID_HOME:?is not set}/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -n 1)
OUTPUT_DIR=app/build/outputs/apk/release

./gradlew :app:assembleRelease

VERSION=$(sed -n 's/.*"versionName": "\(.*\)".*/\1/p' "$OUTPUT_DIR/output-metadata.json")
APK=$OUTPUT_DIR/hush-$VERSION.apk

"$BUILD_TOOLS/zipalign" -f -P 16 4 "$OUTPUT_DIR/app-release-unsigned.apk" "$APK"
"$BUILD_TOOLS/apksigner" sign \
  --ks "$SIGNING_DIR/release.jks" \
  --ks-key-alias hush \
  --ks-pass "file:$SIGNING_DIR/release.pass" \
  --lineage "$SIGNING_DIR/release.lineage" \
  --rotation-min-sdk-version 31 \
  --v1-signing-enabled false \
  --v2-signing-enabled false \
  --v4-signing-enabled false \
  "$APK"
"$BUILD_TOOLS/apksigner" verify --print-certs "$APK"

echo "$APK"
