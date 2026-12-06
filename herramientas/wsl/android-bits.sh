#!/usr/bin/env bash
# Localiza en la base Android lo que es específico de Android/ARM64 (no de Switch ni de FH2).
set -uo pipefail
cd /root/mua/rexglue-sdk-android
echo "== Archivos con __ANDROID__ / ARM64"
grep -rlE "__ANDROID__|REX_PLATFORM_ANDROID|ANDROID|__aarch64__|REX_ARCH_ARM64|_M_ARM64" --include=*.cpp --include=*.h --include=*.c --include=*.inc --include=*.txt --include=*.cmake src include cmake CMakeLists.txt 2>/dev/null | sort > /root/mua/android-files.txt
while read -r f; do
  n=$(grep -cE "__ANDROID__|REX_PLATFORM_ANDROID|ANDROID|__aarch64__|REX_ARCH_ARM64|_M_ARM64" "$f")
  up=/root/mua/rexglue-upstream-0.10.0/$f
  if [ -f "$up" ]; then m=$(grep -cE "__ANDROID__|REX_PLATFORM_ANDROID|ANDROID|__aarch64__|REX_ARCH_ARM64|_M_ARM64" "$up"); else m=new; fi
  echo "$n (upstream $m) $f"
done < /root/mua/android-files.txt
echo "== tools/ de upstream"
ls /root/mua/rexglue-upstream-0.10.0/tools
echo "== codegen: barreras ARM"
diff -u /root/mua/rexglue-upstream-0.10.0/src/codegen/builders/context.cpp src/codegen/builders/context.cpp | head -80
