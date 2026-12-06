#!/usr/bin/env bash
# Sube el proyecto a GitHub y publica el APK como versión (Release): la app la encuentra con «Buscar actualización».
# Se ejecuta en Git Bash de Windows (usa gh, curl y wsl):
#     bash "E:/Port Aliance/herramientas/publicar.sh" "Novedades de esta versión"
# Toma la versión de proyecto/android/AndroidManifest.xml; el APK apk/mua-android-<versión>.apk debe existir.
# La publicación lleva la huella SHA-256 del APK y, si existe firma/virustotal_api.txt (llave de API de VirusTotal,
# fuera del repo), el enlace a su análisis.
set -euo pipefail
export MSYS_NO_PATHCONV=1

RAIZ="E:/Port Aliance"
PROY="$RAIZ/proyecto"
REPO="Christopher0309/mua-android"
NOTAS="${1:-}"

VERSION=$(grep -o 'android:versionName="[^"]*"' "$PROY/android/AndroidManifest.xml" | cut -d'"' -f2)
APK="$RAIZ/apk/mua-android-$VERSION.apk"
[ -f "$APK" ] || { echo "No existe $APK: compila primero."; exit 1; }
SHA=$(sha256sum "$APK" | cut -d' ' -f1)

VT=""
VT_LLAVE="$RAIZ/firma/virustotal_api.txt"
if [ -s "$VT_LLAVE" ]; then
    echo "== VirusTotal: subiendo el APK"
    K=$(tr -d ' \r\n' < "$VT_LLAVE")
    # Más de 32 MB: hay que pedir primero una dirección de subida.
    URL=$(curl -s -H "x-apikey: $K" https://www.virustotal.com/api/v3/files/upload_url | sed -n 's/.*"data": *"\([^"]*\)".*/\1/p')
    curl -s -H "x-apikey: $K" -F "file=@$APK" "$URL" > /dev/null
    VT="https://www.virustotal.com/gui/file/$SHA"
    echo "   análisis: $VT (tarda unos minutos en completarse)"
else
    echo "AVISO: sin $VT_LLAVE no se analiza en VirusTotal."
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

CUERPO="${NOTAS:-Versión $VERSION}

---
**Verificación / Verification**
- SHA-256 \`mua-android-$VERSION.apk\`: \`$SHA\`
${VT:+- VirusTotal: $VT}
- Compilado desde el código de este repositorio en la etiqueta \`v$VERSION\`. No incluye archivos del juego: necesitas tu propia copia.
- Built from this repository's source at tag \`v$VERSION\`. No game files included: you need your own copy."

if gh release view "v$VERSION" --repo "$REPO" >/dev/null 2>&1; then
    echo "La versión v$VERSION ya estaba publicada: se reemplaza su APK y sus notas."
    gh release upload "v$VERSION" "$APK" --repo "$REPO" --clobber
    gh release edit "v$VERSION" --repo "$REPO" --notes "$CUERPO"
else
    gh release create "v$VERSION" "$APK" --repo "$REPO" --title "MUA Android $VERSION" --notes "$CUERPO" --latest
fi
echo "== publicada v$VERSION (SHA-256 $SHA)"
