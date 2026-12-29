#!/bin/bash
# setup.sh [OUT] : once, before the build without the Android SDK. Fetches everything it stands on and makes the app's resources in OUT (build/here).
# Ubuntu: apt install openjdk-21-jdk gradle llvm aapt dalvik-exchange dexdump zipalign apksigner unzip zip python3
set -e; cd "$(dirname "$0")/.."; O=$(realpath -m "${1:-build/here}"); mkdir -p "$O"
tools/libs.sh
gradle -q -p tools/fetch get "-Pto=$O"
# Android's own table of resources, in the older layout that Ubuntu's aapt can read.
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT; unzip -qo "$O/android.jar" AndroidManifest.xml resources.arsc -d "$W"; mv "$W/resources.arsc" "$W/new.arsc"; python3 tools/widen.py "$W/new.arsc" "$W/resources.arsc"
rm -f "$O/framework.apk"; (cd "$W" && zip -q -0 "$O/framework.apk" AndroidManifest.xml resources.arsc)
tools/res.sh "$O" "$O/framework.apk"; echo "ready: gradle :here:compileKotlin -Phere, then tools/apk.sh $O"
