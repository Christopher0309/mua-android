#!/usr/bin/env bash
# Crea /root/mua/rexglue-mua: ReXGlue v0.10.0 + parches de MUA (todos menos *.windows.patch), como repo git
# con un commit por etapa, y compila la herramienta de codegen (rexglue) para el host linux-amd64.
set -euo pipefail
W=/root/mua
SRC=$W/rexglue-mua
PATCHES=$W/mua-recomp/patches/rexglue-sdk
. "$PATCHES/baseline.env"

if [ ! -d "$SRC/.git" ]; then
  git clone --branch "$SDK_TAG" --depth 1 --recurse-submodules --shallow-submodules --jobs 8 "$SDK_REPO" "$SRC"
fi
cd "$SRC"
git merge-base --is-ancestor "$SDK_COMMIT" HEAD || { echo "commit inesperado"; exit 1; }
git config user.email port@local; git config user.name port

if ! git log --format=%s | grep -q "^MUA patches"; then
  n=0
  for p in $(ls "$PATCHES"/*.patch | sort); do
    case "$p" in *.windows.patch) continue ;; esac
    git apply "$p" || { echo "FALLA: $(basename "$p")"; exit 1; }
    n=$((n+1))
  done
  git add -A
  git commit -qm "MUA patches ($n, linux set)"
  echo "Aplicados $n parches"
fi

echo "== Targets de codegen"
grep -rn "add_executable" --include=CMakeLists.txt src tools 2>/dev/null | head
cmake --preset linux-amd64 -DCMAKE_C_COMPILER=clang-20 -DCMAKE_CXX_COMPILER=clang++-20 > $W/rexglue-mua-configure.log 2>&1 || { tail -30 $W/rexglue-mua-configure.log; exit 1; }
cmake --build out/build/linux-amd64 --config Release --target rexglue --parallel > $W/rexglue-mua-build.log 2>&1 || { tail -40 $W/rexglue-mua-build.log; exit 1; }
find out/build/linux-amd64 -name rexglue -type f -executable
echo LISTO
