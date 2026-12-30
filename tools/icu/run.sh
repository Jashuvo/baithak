#!/bin/bash
# run.sh ASM MAIN TEST CLASSPATH : the core's tests on Android's own text engine. "gradle :core:icuTest -PcoreOnly" calls it.
# Android's java.util.regex stands on ICU and not on Java's own engine, and refuses some patterns that Java takes. A pattern
# like that brings the app down only on a phone. So the classes are rewritten to use ICU, and every test runs once more.
set -e; HERE=$(cd "$(dirname "$0")" && pwd); W=$HERE/../../build/icu; mkdir -p "$W/cls"; ASM=$1; MAIN=$2; TEST=$3; ALL=$4
LIB=$(ls /usr/lib/*/libicui18n.so.?? /usr/lib64/libicui18n.so.?? 2>/dev/null | tail -1); [ -n "$LIB" ] || { echo "ICU is not here: install libicu (Debian, Ubuntu) or libicu (Fedora)"; exit 1; }
N=${LIB##*.}; JH=$(java -XshowSettings:properties -version 2>&1 | sed -n 's/.*java.home = //p')
cc -O2 -shared -fPIC -DN="$N" -I"$JH/include" -I"$JH/include/linux" -o "$W/librx.so" "$HERE/rx.c" "$LIB" "${LIB/i18n/uc}"
javac -nowarn -cp "$ASM" -d "$W/cls" "$HERE"/*.java "$HERE"/icu/*.java
STD=$(tr ':' '\n' <<< "$ALL" | grep '/kotlin-stdlib-[0-9]' | head -1); turn() { java -cp "$W/cls:$ASM" ToIcu "$@"; }
turn "$W/std.jar" "$STD"; IFS=:; turn "$W/main.jar" $MAIN; turn "$W/test.jar" $TEST; unset IFS
java -Xmx3g -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Drx="$W/librx.so" $BAITHAK_JAVA -cp "$W/cls:$W/test.jar:$W/main.jar:$W/std.jar:$ALL" Tests "$W/test.jar" 2>&1 | grep -v "^WARN"; exit "${PIPESTATUS[0]}"
