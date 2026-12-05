#!/usr/bin/env bash
# Compila la versión de prueba para PC (Linux x86-64, WSL) con el mismo código que el APK.
set -euo pipefail
SRC=/root/mua/proyecto
B=/root/mua/build-pc
rsync -a --delete "/mnt/e/Port Aliance/proyecto/" "$SRC/"
[ "${1:-}" = clean ] && rm -rf "$B"
if [ ! -f "$B/build.ninja" ]; then
  cmake -S "$SRC/android/cpp" -B "$B" -G Ninja -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_C_COMPILER=clang-20 -DCMAKE_CXX_COMPILER=clang++-20 -DREXGLUE_USE_D3D12=OFF \
    > /root/mua/pc-configure.log 2>&1 || { grep -iE "error" -A5 /root/mua/pc-configure.log | head -30; exit 1; }
fi
cmake --build "$B" --target main -- -k 0 -j22 > /root/mua/pc-build.log 2>&1
rc=$?
echo "build rc=$rc"
grep -E "error:" /root/mua/pc-build.log | sed 's|/root/mua/||' | sort | uniq -c | sort -rn | head -30
find "$B" -maxdepth 1 -name mua_pc_test -type f | xargs -r ls -la
