#!/usr/bin/env bash
# Fusión de tres vías de archivos de la base Android sobre rexglue-mua:
#   base = upstream v0.10.0, nuestro = rexglue-mua (con parches MUA), suyo = rexglue-sdk-android.
# Los archivos nuevos (no existen en upstream) se copian. Informa conflictos sin abortar.
# Uso: merge-android.sh archivo1 [archivo2 ...]   (rutas relativas a la raíz del SDK)
set -uo pipefail
W=/root/mua
UP=$W/rexglue-upstream-0.10.0
OURS=$W/rexglue-mua
THEIRS=$W/rexglue-sdk-android
cd "$OURS"
git checkout -q android 2>/dev/null || git checkout -q -b android
for f in "$@"; do
  if [ ! -f "$THEIRS/$f" ]; then echo "NO EXISTE en Android: $f"; continue; fi
  if [ ! -f "$UP/$f" ]; then
    mkdir -p "$(dirname "$OURS/$f")"; cp "$THEIRS/$f" "$OURS/$f"; echo "NUEVO     $f"; continue
  fi
  if cmp -s "$UP/$f" "$THEIRS/$f"; then echo "SIN CAMBIO $f"; continue; fi
  git merge-file -L mua -L upstream -L android "$OURS/$f" "$UP/$f" "$THEIRS/$f"
  rc=$?
  if [ $rc -eq 0 ]; then echo "FUSIONADO $f"; else echo "CONFLICTO $f ($rc)"; fi
done
