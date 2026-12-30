#!/bin/bash
# apk.sh OUT : packs the app into an installable file without the Android SDK, from what gradle :here:compileKotlin makes.
# Ubuntu packages used: aapt, dalvik-exchange, zipalign, apksigner. From Maven Central: ProGuard, Android's own classes.
export JAVA_TOOL_OPTIONS=; set -e; cd "$(dirname "$0")/.."; O=$(realpath "$1"); T=$O/apk; exec 9> "$O/lock"; flock 9; M=~/.gradle/caches/modules-2/files-2.1
# What is packed is what the code says now, not what was compiled some time ago.
(set -o pipefail; OUT=$O gradle -q --console=plain -Phere :here:compileKotlin 2>&1 | { grep -vE '^w:|^Picked' || true; })
jar() { find $M -name "$1" | head -1; }
AA=$(jar 'android-all-16-*.jar'); STD=$(jar 'kotlin-stdlib-2.4.21.jar'); PG=$(for j in 'proguard-base-*.jar' 'proguard-core-*.jar' 'gson-2.11*.jar' 'log4j-api-*.jar' 'log4j-core-*.jar' 'json-2023*.jar' kotlin-metadata-jvm-2.4.0.jar kotlin-stdlib-2.4.0.jar; do jar "$j"; done | grep -v sources | tr '\n' ':')
JM=$(dirname $(dirname $(readlink -f $(which javac))))/jmods
rm -rf "$T"; mkdir -p "$T/lib/arm64-v8a" "$T/r"
javac -source 8 -target 8 -nowarn -d "$T/r" "$O/gen/com/jubayed/baithak/R.java" 2>/dev/null
ASM=$(jar 'asm-9.11.1.jar'):$(jar 'asm-tree-9.11.1.jar'); K=0
for j in "$STD" here/build/conscrypt/classes.jar app/libs/sherpa-onnx-classes.jar app/libs/onnxruntime-classes.jar; do K=$((K+1)); java -cp "$ASM" tools/Plain.java "$j" "$T/plain$K.jar"; done
cat > "$T/here.pro" <<P
-injars $(realpath here/build/classes/kotlin/main)
-injars $T/r
-injars $T/plain1.jar(!META-INF/**,!**.kotlin_builtins)
-injars $T/plain2.jar(!META-INF/**)
-injars $T/plain3.jar(!META-INF/**)
-injars $T/plain4.jar(!META-INF/**)
-outjars $T/small.jar
-libraryjars $JM/java.base.jmod(!**.jar;!module-info.class)
-libraryjars $JM/java.logging.jmod(!**.jar;!module-info.class)
-libraryjars $AA(!META-INF/**,!java/**,!kotlin/**,!kotlinx/**)
-include $(realpath app/rules.pro)
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider
-keep public class * extends android.app.backup.BackupAgent
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
-keep class org.conscrypt.** { native <methods>; }
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }
-assumenosideeffects class kotlin.jvm.internal.Intrinsics { static void checkNotNullParameter(java.lang.Object, java.lang.String); static void checkParameterIsNotNull(java.lang.Object, java.lang.String); static void checkNotNullExpressionValue(java.lang.Object, java.lang.String); }
-dontwarn **
-dontnote **
-ignorewarnings
-android
-dontpreverify
-optimizationpasses 3
# Narrowing a parameter to one class once left a caller behind that still asked for the wide one.
-optimizations !method/specialization/**,!code/simplification/arithmetic,!code/simplification/cast,!field/*,!class/merging/*,!code/allocation/variable
-allowaccessmodification
-printmapping $O/mapping.txt
P
cat app/conscrypt.pro >> "$T/here.pro"
java -Xmx2g -cp "$PG" proguard.ProGuard "@$T/here.pro" > "$O/proguard.log" 2>&1 || { tail -20 "$O/proguard.log"; exit 1; }
java -cp "$ASM" tools/Links.java "$T/small.jar" "$AA"
java -cp "$ASM" tools/JavaOf.java "$T/small.jar" B
dalvik-exchange --dex --min-sdk-version=28 --output="$T/classes.dex" "$T/small.jar"
! dexdump -d "$T/classes.dex" | grep -m1 -E 'invoke-custom|invoke-polymorphic' || { echo "something is still left to the virtual machine"; exit 1; }
# Android looks up what the manifest names by its name, before any code of the app runs: one missing class and the app never opens.
dexdump "$T/classes.dex" | grep 'Class descriptor' > "$T/classes.txt"
aapt dump xmltree "$O/res.apk" AndroidManifest.xml | awk '/^ *E: /{e=$2} /android:name\(/ && e ~ /^(application|activity|service|receiver|provider)$/ {match($0, /="[^"]*"/); print substr($0, RSTART + 2, RLENGTH - 3)}' | sort -u | while read -r c; do
    case $c in .*) c=com.jubayed.baithak$c;; esac; grep -qF "'L${c//./\/};'" "$T/classes.txt" || { echo "the manifest names $c, and it is not in the app"; exit 1; }; done
cp "$O/res.apk" "$T/raw.apk"; cp app/libs/arm64-v8a/*.so "$T/lib/arm64-v8a/"; cp here/build/conscrypt/jni/arm64-v8a/*.so "$T/lib/arm64-v8a/"
(cd "$T" && zip -q -9 raw.apk classes.dex lib/arm64-v8a/*)
zipalign -f -p 4 "$T/raw.apk" "$T/aligned.apk"
apksigner sign --ks "${KEYS:?the key that signs the app}" --ks-pass "file:${KEYS}.pass" --min-sdk-version 31 --v2-signing-enabled true --v3-signing-enabled true --out "$O/Baithak.apk" "$T/aligned.apk"
# Android 11 and newer refuse an app whose resource table is packed or out of line.
python3 -I - "$O/Baithak.apk" <<'P'
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1]); i = z.getinfo('resources.arsc'); f = open(sys.argv[1], 'rb'); f.seek(i.header_offset + 26); n = int.from_bytes(f.read(2), 'little') + int.from_bytes(f.read(2), 'little')
assert i.compress_type == 0 and (i.header_offset + 30 + n) % 4 == 0, 'resources.arsc is packed or out of line'; assert z.testzip() is None
P
apksigner verify --min-sdk-version 31 "$O/Baithak.apk" && ls -la "$O/Baithak.apk"
