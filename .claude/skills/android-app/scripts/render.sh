#!/usr/bin/env bash
# Render an app's screens to PNG files without a device, using Robolectric in a throwaway copy.
# Usage: bash render.sh <output folder> [weather|alarm|ps-spotify|ps-chess|ps-mastermind]
set -euo pipefail
out="$(mkdir -p "${1:?usage: render.sh <output folder>}" && cd "$1" && pwd)"
module="${2:-weather}"
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
src="$(cd "$here/../../../../android-app" && pwd)"
work="$HOME/android-render"
mkdir -p "$work"
rsync -a --delete --exclude=local.properties --exclude=gradle/gradle-daemon-jvm.properties \
    --exclude=build/ --exclude=.gradle/ --exclude=.kotlin/ --exclude=.idea/ "$src/" "$work/"
case "$module" in
    weather) test=RenderTest.kt package=weather ;;
    alarm) test=AlarmRenderTest.kt package=psspotify ;;
    ps-spotify) test=FoldersRenderTest.kt package=psfolders ;;
    ps-chess) test=ChessRenderTest.kt package=pschess ;;
    ps-mastermind) test=MastermindRenderTest.kt package=psmastermind ;;
    *) echo "unknown module: $module" >&2; exit 1 ;;
esac
cp "$here/$test" "$work/$module/src/test/java/com/quantithaca/$package/"

cat >> "$work/$module/build.gradle.kts" <<EOF

android.testOptions.unitTests.isIncludeAndroidResources = true

dependencies {
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

tasks.withType<Test>().configureEach {
    // The test process does its own downloads, so it needs the container's proxy as well
    systemProperty("https.proxyHost", "proxy")
    systemProperty("https.proxyPort", "3128")
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    systemProperty("out", "$out")
    maxHeapSize = "2g"
    outputs.upToDateWhen { false }
}
EOF

cd "$work"
export ORG_GRADLE_PROJECT_spotifyFoldersClientId=none # any value, so that the app offers to sign in
trap "bash ./gradlew --stop >/dev/null" EXIT
bash ./gradlew --console=plain --no-build-cache ":$module:testDebugUnitTest" --tests '*RenderTest'
ls -l "$out"
