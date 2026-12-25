#!/usr/bin/env bash
# Build in the dev container on a copy of the project: avoids the slow C: mount
# and settings Android Studio writes for Windows (sdk.dir, daemon Java version).
# Usage: bash container-build.sh [gradle tasks...]
set -euo pipefail
src="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
dst="$HOME/android-build"
mkdir -p "$dst"
rsync -a --delete --exclude=local.properties --exclude=gradle/gradle-daemon-jvm.properties --exclude=build/ --exclude=.gradle/ \
    --exclude=.kotlin/ --exclude=.idea/ "$src/" "$dst/"
cd "$dst"
[ $# -gt 0 ] || set -- testDebugUnitTest lintDebug assembleDebug
# Stop the Gradle daemon afterwards: it would otherwise hold several GB of WSL memory.
trap "bash ./gradlew --stop >/dev/null" EXIT
bash ./gradlew --console=plain "$@"
