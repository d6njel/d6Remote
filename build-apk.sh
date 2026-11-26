#!/usr/bin/env bash
# Baut und testet die App (Release mit R8, signiert mit dem Debug-Schlüssel des bauenden Rechners) und legt die APK als
# ~/d6Remote.apk ab bzw. unter dem ersten Argument. Installiert nichts.
#
# JDK (ab 21): Umgebungsvariable D6_JDK, sonst "d6.jdk=" in local.properties, sonst JAVA_HOME.
# Android-SDK: "sdk.dir=" in local.properties, sonst ANDROID_HOME bzw. ANDROID_SDK_ROOT.
set -euo pipefail
root=$(cd "$(dirname "$(readlink -f "$0")")" && pwd)
out=$(realpath -m "${1:-$HOME/d6Remote.apk}")

property() {
    [ -f "$root/local.properties" ] || return 0
    sed -n "s/^$1=//p" "$root/local.properties" | tail -n 1
}

jdk=${D6_JDK:-}
[ -n "$jdk" ] || jdk=$(property 'd6\.jdk')
[ -n "$jdk" ] || jdk=${JAVA_HOME:-}
help="JDK 21 angeben: D6_JDK=/pfad/zum/jdk ./build-apk.sh, oder in local.properties die Zeile d6.jdk=/pfad/zum/jdk"
[ -n "$jdk" ] && [ -x "$jdk/bin/java" ] || { echo "build-apk.sh: JDK fehlt: ${jdk:-nicht angegeben}. $help" >&2; exit 1; }
major=$("$jdk/bin/java" -version 2>&1 | sed -n 's/.* version "\([0-9]*\).*/\1/p' | head -n 1)
[ -n "$major" ] && [ "$major" -ge 21 ] || { echo "build-apk.sh: JDK zu alt oder unbekannt: $jdk. $help" >&2; exit 1; }

sdk=$(property 'sdk\.dir')
[ -n "$sdk" ] || sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
[ -n "$sdk" ] && [ -d "$sdk/platforms" ] || {
    echo "build-apk.sh: Android-SDK fehlt: ${sdk:-nicht angegeben}. In local.properties sdk.dir=/pfad/zum/sdk eintragen oder ANDROID_HOME setzen." >&2
    exit 1
}

export JAVA_HOME="$jdk"
export ANDROID_HOME="$sdk"
cd "$root"
gradle() { ./gradlew -Porg.gradle.java.installations.paths="$jdk" "$@"; }
gradle --offline testDebugUnitTest assembleRelease || gradle testDebugUnitTest assembleRelease
cp app/build/outputs/apk/release/app-release.apk "$out"
echo "Fertig: $out"
