#!/usr/bin/env bash
# Configura y compila el runtime de ReXGlue + plugin GPU para Android arm64.
set -uo pipefail
. /etc/profile.d/mua-android.sh
P=/root/mua/proyecto
rsync -a --delete "/mnt/e/Port Aliance/proyecto/" "$P/"
B=/root/mua/build-android
TARGETS="${TARGETS:-rexruntime rexgpu-xenos}"
if [ ! -f "$B/build.ninja" ]; then
  cmake -S "$P/android/cpp" -B "$B" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_shared \
    -DCMAKE_BUILD_TYPE=Release > /root/mua/android-configure.log 2>&1 || { grep -E "Error|error" -A5 /root/mua/android-configure.log | head -40; exit 1; }
  echo "configurado"
fi
cmake --build "$B" --target $TARGETS -- -k 0 -j22 > /root/mua/android-build.log 2>&1
rc=$?
echo "build rc=$rc"
grep -E "error:" /root/mua/android-build.log | sed 's|/root/mua/rexglue-mua/||' | sort | uniq -c | sort -rn | head -40
grep -E "FAILED:" /root/mua/android-build.log | wc -l
tail -3 /root/mua/android-build.log
