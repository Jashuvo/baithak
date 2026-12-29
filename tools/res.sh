#!/bin/bash
# res.sh OUT ANDROID_JAR : the app's resources and R.java, without the Android SDK (Ubuntu's own aapt).
set -e; cd "$(dirname "$0")/.."; O=$1; A=$2; mkdir -p "$O/gen"
V=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts); C=$(grep -oP 'versionCode = \K[0-9]+' app/build.gradle.kts)
sed -E 's/<manifest /<manifest package="com.jubayed.baithak" /; s/ xmlns:tools="[^"]*"//; s/ tools:[a-zA-Z]+="[^"]*"//g; s#^    <application#    <uses-sdk android:minSdkVersion="31" android:targetSdkVersion="36" />\n&#' app/src/main/AndroidManifest.xml > "$O/AndroidManifest.xml"
aapt package -f -m -0 ttf -J "$O/gen" -M "$O/AndroidManifest.xml" -S app/src/main/res -A app/src/main/assets -I "$A" --min-sdk-version 31 --target-sdk-version 36 --version-code "$C" --version-name "$V" -F "$O/res.apk"
