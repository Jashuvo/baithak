#!/bin/bash
# opens.sh OUT [test] : opens the app from its packed classes (OUT/apk/small.jar, made by apk.sh) and its packed file, not from what they were made of.
# Run it before an update goes out: a class that packing left out or renamed shows only here.
export JAVA_TOOL_OPTIONS=; set -e; cd "$(dirname "$0")/.."; O=$(realpath "$1"); W=${WORK:-$O/opens}; H=here/build; SMALL=${SMALL:-$O/apk/small.jar}; N=${BAITHAK_NATIVE:-$PWD/local/native}
AA=$(find ~/.gradle/caches/modules-2 -name 'android-all-16-*.jar' | head -1); L=$(ls "$O"/tlibs/*.jar | grep -vE 'conscrypt-openjdk|annotations-13|kotlin-stdlib|kotlin-test' | tr '\n' ':')$(find ~/.gradle/caches/modules-2 -name 'conscrypt-openjdk-uber-2.10.0.jar')
[ -f "$H/robolectric/com/android/tools/test_config.properties" ] || OUT=$O gradle -q :here:ready -Phere
mkdir -p "$W/t" "$W/c/com/android/tools"; javac -nowarn -d "$W/t" -cp "$L:$AA" app/src/test/java/com/jubayed/baithak/OpensTest.java 2>&1 | grep -v "^Note" || true
sed "s#^android_resource_apk=.*#android_resource_apk=$O/Baithak.apk#" "$H/robolectric/com/android/tools/test_config.properties" > "$W/c/com/android/tools/test_config.properties"
# An ordinary Java machine wants the notes for its checker that Android does without, and its own build of Conscrypt.
M=~/.gradle/caches/modules-2/files-2.1; PG=$(for j in 'proguard-base-*.jar' 'proguard-core-*.jar' 'gson-2.11*.jar' 'log4j-api-*.jar' 'log4j-core-*.jar' 'json-2023*.jar' kotlin-metadata-jvm-2.4.0.jar kotlin-stdlib-2.4.0.jar; do find $M -name "$j" | grep -v sources | head -1; done | tr '\n' ':')
rm -f "$W/checked.jar"; java -cp "$PG" proguard.ProGuard -injars "$SMALL(!org/conscrypt/**)" -outjars "$W/checked.jar" -libraryjars "$(dirname $(dirname $(readlink -f $(which javac))))/jmods/java.base.jmod(!**.jar;!module-info.class)" -libraryjars "$AA(!META-INF/**,!java/**,!kotlin/**,!kotlinx/**)" -dontshrink -dontoptimize -dontobfuscate -dontwarn '**' -dontnote '**' -ignorewarnings -keepattributes '*' > "$W/proguard.log" 2>&1 || { tail "$W/proguard.log"; exit 1; }
cat > "$W/One.java" <<'J'
import org.junit.runner.*;
public class One { public static void main(String[] a) throws Exception { boolean ok = true; for (int i = 1; i < a.length; i++) { Result r = new JUnitCore().run(Request.method(Class.forName(a[0]), a[i])); for (var f : r.getFailures()) { String t = f.getTrace(); System.out.println(t.substring(0, Math.min(5000, t.length()))); } System.out.println(a[i] + (r.wasSuccessful() ? r.getIgnoreCount() + r.getAssumptionFailureCount() > 0 ? ": left out" : ": fine" : ": FAILED")); ok &= r.wasSuccessful(); } System.exit(ok ? 0 : 1); } }
J
javac -d "$W/t" -cp "$L" "$W/One.java"; shift; [ $# -gt 0 ] || set -- whatTheManifestNamesIsThere aNewPhone withCalls afterTheUpdate $([ -d "$N/ort" ] && echo listening aCallIsWritten)
LD_LIBRARY_PATH=$N/ort:$N/sherpa-onnx/native/linux-x64 java -Xverify:all -Xmx2500m $JX -Donnxruntime.native.path=$N/ort -Djava.library.path=$N/sherpa-onnx/native/linux-x64 $(for p in lang nio util net io; do echo "--add-opens=java.base/java.$p=ALL-UNNAMED"; done) -Drobolectric.offline=true -Drobolectric.dependency.dir=$H/robolectric/deps -Drobolectric.enabledSdks=36 -Drobolectric.graphicsMode=NATIVE ${KEPT:+-Dbaithak.kept=$KEPT} ${BEFORE:+-Dbaithak.before=$BEFORE} ${OVER:+-Dbaithak.over=$OVER} ${MIC:+-Dbaithak.mic=$MIC} \
 -cp "$W/t:$W/checked.jar:$W/c:$H/classes/java/test:$L:$AA" One com.jubayed.baithak.OpensTest "$@"
