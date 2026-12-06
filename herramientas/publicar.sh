#!/usr/bin/env bash
# Sube el proyecto a GitHub (repositorio PRIVADO) y publica el APK como versión, para que la app lo vea en
# Ajustes › Actualizaciones. Se ejecuta en Git Bash de Windows (usa gh y wsl):
#     bash "E:/Port Aliance/herramientas/publicar.sh" "Novedades de esta versión"
# Toma la versión de proyecto/android/AndroidManifest.xml; el APK apk/mua-android-<versión>.apk debe existir.
set -euo pipefail
export MSYS_NO_PATHCONV=1

RAIZ="E:/Port Aliance"
PROY="$RAIZ/proyecto"
REPO="Christopher0309/mua-android"
NOTAS="${1:-}"

VERSION=$(grep -o 'android:versionName="[^"]*"' "$PROY/android/AndroidManifest.xml" | cut -d'"' -f2)
APK="$RAIZ/apk/mua-android-$VERSION.apk"
[ -f "$APK" ] || { echo "No existe $APK: compila primero."; exit 1; }

# Nunca subir a un repositorio público: el APK lleva el código del juego recompilado.
if [ "$(gh repo view "$REPO" --json visibility --jq .visibility)" != "PRIVATE" ]; then
    echo "$REPO no es privado: no se sube nada."; exit 1
fi

echo "== copia de herramientas y parches del juego al proyecto"
wsl.exe -d Ubuntu-24.04 -u root bash -c 'tr -d "\r" < "/mnt/e/Port Aliance/herramientas/wsl/respaldo_repo.sh" | bash'

cd "$PROY"
git add -A
if ! git diff --cached --quiet; then
    git commit -q -m "$VERSION: ${NOTAS:-publicación}"
fi
git push -q origin HEAD
echo "== código subido"

if gh release view "v$VERSION" --repo "$REPO" >/dev/null 2>&1; then
    echo "La versión v$VERSION ya estaba publicada: se reemplaza su APK."
    gh release upload "v$VERSION" "$APK" --repo "$REPO" --clobber
else
    gh release create "v$VERSION" "$APK" --repo "$REPO" --title "MUA Android $VERSION" \
        --notes "${NOTAS:-Versión $VERSION}" --latest
fi
echo "== publicada v$VERSION: la app la verá en Ajustes › Actualizaciones"
