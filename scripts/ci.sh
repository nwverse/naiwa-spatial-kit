#!/usr/bin/env bash
# Standalone gate for the shared spatial kit: JVM unit tests + Android library builds, 0 failures / 0 warnings.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-$HOME/apps/jdk21/Contents/Home}"
./gradlew --no-daemon --warning-mode=fail clean \
  :spatial-audio-logic:test :spatial-stage-logic:test \
  :spatial-audio-android:assembleRelease :spatial-stage-android:assembleRelease
echo "CI OK"
