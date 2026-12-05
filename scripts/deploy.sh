#!/bin/zsh
# Compila la release, la installa sulla TV, precompila (AOT) e la avvia.
# Uso: scripts/deploy.sh [IP:PORTA]   (default: primo dispositivo adb collegato)
set -e
cd "$(dirname "$0")/.."
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
ADB=/opt/homebrew/share/android-commandlinetools/platform-tools/adb
if [[ -n "$1" ]]; then $ADB connect "$1" >/dev/null; S=(-s "$1"); else S=(); fi
./gradlew assembleRelease -q
$ADB $S install -r app/build/outputs/apk/release/app-release.apk
$ADB $S shell cmd package compile -m speed -f com.iptvapp.tv >/dev/null
$ADB $S shell am force-stop com.iptvapp.tv
$ADB $S shell am start -n com.iptvapp.tv/.MainActivity
