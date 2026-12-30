#!/bin/bash
# libs.sh : fetches the ready-made libraries that Baithak runs on, from where their makers publish them, and puts them in app/libs and core/libs.
# Needs curl, unzip, tar, python3, llvm-strip, clang, ld.lld and a JDK (Ubuntu: apt install llvm clang lld openjdk-21-jdk). Every file is checked, before and after.
# DOWNLOADS=folder keeps the 130 MB of downloads there and uses what is there already.
set -e; cd "$(dirname "$0")/.."; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT; D=${DOWNLOADS:-$W}; L=app/libs/arm64-v8a; mkdir -p $L core/libs
get() { [ -f "$D/$2" ] || { echo "getting ${1##*/}"; curl -fsSL --retry 5 --retry-all-errors -o "$D/$2.part" "$1"; mv "$D/$2.part" "$D/$2"; }; echo "$3  $D/$2" | sha256sum -c --quiet; }
get https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar sherpa.aar 1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc
get https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.28.0/onnxruntime-android-1.28.0.aar ort.aar f351a0638696f54b35184290dbc001d66daae17281ad0b548d2c70347d53b8a9
get https://github.com/ggml-org/llama.cpp/releases/download/b12939/llama-b12939-bin-android-arm64.tar.gz llama.tgz d184c4340da71794fa2a0b3e0dd979ca67816fc1866172a5e5392ad286eaf19d
get https://files.pythonhosted.org/packages/48/47/5f90250ae7f7f696a28ca7c1874e91f8738a79cba6d9998b77d6b95b36ce/litert_lm_api-0.21.0-py3-none-android_23_arm64_v8a.whl litert.whl 513ff0b4d18e54258889715e57e1587357faa373cfaee23db86315680b03d98f
unzip -qo "$D/sherpa.aar" -d "$W/sherpa"; unzip -qo "$D/ort.aar" -d "$W/ort"; mkdir "$W/llama"; tar xf "$D/llama.tgz" -C "$W/llama" --strip-components=1
# Speech: sherpa-onnx, the ONNX Runtime it brings, and the Java half of that runtime from its own maker (see ortver.py for the one name that is changed in it).
cp "$W"/sherpa/jni/arm64-v8a/lib{sherpa-onnx-jni,onnxruntime}.so "$W/ort/jni/arm64-v8a/libonnxruntime4j_jni.so" $L/; python3 tools/ortver.py $L/libonnxruntime4j_jni.so VERS_1.28.0 VERS_1.28.2
cp "$W/sherpa/classes.jar" app/libs/sherpa-onnx-classes.jar; cp "$W/ort/classes.jar" app/libs/onnxruntime-classes.jar; cp app/libs/*.jar core/libs/
# Notes: Google's LiteRT-LM, as Google publishes it for Android in its Python package, and the bridge to it, which is built here.
unzip -qoj "$D/litert.whl" litert_lm/liblitert-lm.so -d $L; chmod 755 $L/liblitert-lm.so; tools/lm.sh
# Notes from a .gguf model: llama.cpp's server and what it needs, without the names of its inner parts, which make up most of it. The program is called a library, because Android only unpacks those.
for f in libggml-base libggml libggml-cpu-android_armv8.0_1 libggml-cpu-android_armv8.2_1 libggml-cpu-android_armv8.2_2 libggml-cpu-android_armv8.6_1 libllama libllama-common libllama-server-impl libmtmd; do llvm-strip --strip-all -o $L/$f.so "$W/llama/$f.so"; done
llvm-strip --strip-all -o $L/libllama_server.so "$W/llama/llama-server"
(cd app/libs && sha256sum -c --quiet ../../tools/libs.sum) && echo "all $(wc -l < tools/libs.sum) libraries are in place, the same as in the published app"
