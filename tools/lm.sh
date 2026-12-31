#!/bin/bash
# lm.sh : builds the bridge to the language model's engine, app/src/main/c/lm.c, with an ordinary clang and lld and without Android's NDK.
# lm.sh            libbaithak_lm.so for the phone, into app/libs/arm64-v8a, where tools/libs.sh has put liblitert-lm.so
# lm.sh FOLDER     the same bridge for this computer, beside the liblitert-lm.so in FOLDER (from the Linux package litert-lm-api on PyPI), for the tests
set -e; cd "$(dirname "$0")/.."; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT; export JAVA_TOOL_OPTIONS=
JH=$(java -XshowSettings:properties -version 2>&1 | sed -n 's/.*java.home = //p'); [ -f "$JH/include/jni.h" ] || { echo "a whole JDK is needed, with include/jni.h"; exit 1; }
# jni.h asks for two headers of the C library, of which nothing is used here.
mkdir "$W/h"; echo > "$W/h/stdio.h"
D=${1:-app/libs/arm64-v8a}; T=$([ -n "$1" ] || echo --target=aarch64-linux-android31)
clang $T -O2 -Wall -Wextra -Werror -ffreestanding -fPIC -fvisibility=hidden -fno-stack-protector -mno-outline-atomics -isystem "$W/h" -isystem "$JH/include" -isystem "$JH/include/linux" -c app/src/main/c/lm.c -o "$W/lm.o" 2>"$W/log" || clang $T -O2 -Wall -Wextra -Werror -ffreestanding -fPIC -fvisibility=hidden -fno-stack-protector -isystem "$W/h" -isystem "$JH/include" -isystem "$JH/include/linux" -c app/src/main/c/lm.c -o "$W/lm.o"
ld.lld -shared -z max-page-size=16384 -z now -z relro --hash-style=gnu --build-id=none -soname libbaithak_lm.so --rpath '$ORIGIN' -o "$D/libbaithak_lm.so" "$W/lm.o" "$D/liblitert-lm.so"
llvm-strip --strip-unneeded "$D/libbaithak_lm.so"
# Whatever it still wants from elsewhere has to be one of the engine's functions, or the one that lists what is loaded, which every phone has.
if llvm-nm -D --undefined-only "$D/libbaithak_lm.so" | grep -v "litert_lm_\|w dl_iterate_phdr"; then echo "that should not be needed"; exit 1; fi
echo "$D/libbaithak_lm.so, $(stat -c %s "$D/libbaithak_lm.so") bytes"
