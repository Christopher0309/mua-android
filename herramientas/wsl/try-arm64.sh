#!/usr/bin/env bash
# Compila algunos archivos del código recompilado de MUA1 para Android arm64 (prueba de portabilidad).
set -uo pipefail
. /etc/profile.d/mua-android.sh
NDK=$ANDROID_NDK_HOME
CXX="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang++ --target=aarch64-linux-android29"
SDK=${SDK:-/root/mua/rexglue-mua}
GEN=/root/mua/mua-recomp/generated/mua1
OUT=/root/mua/arm64-test
mkdir -p "$OUT"
INC="-I$SDK/include -I$GEN -I/root/mua/mua-recomp/src"
for d in $SDK/thirdparty/simde $SDK/thirdparty/*/include; do [ -d "$d" ] && INC="$INC -I$d"; done
FLAGS="-std=c++23 -O2 -march=armv8.2-a -fno-strict-aliasing -w"
files="${FILES:-marvel_ultimate_alliance_init.cpp marvel_ultimate_alliance_recomp.0.cpp marvel_ultimate_alliance_recomp.100.cpp}"
for f in $files; do
  start=$(date +%s)
  if $CXX $FLAGS $INC -c "$GEN/$f" -o "$OUT/${f%.cpp}.o" 2> "$OUT/${f%.cpp}.err"; then
    echo "OK   $f ($(( $(date +%s) - start ))s, $(stat -c %s "$OUT/${f%.cpp}.o") bytes)"
  else
    echo "FALLA $f"; grep -m 12 -E "error" "$OUT/${f%.cpp}.err"
  fi
done
