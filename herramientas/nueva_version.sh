#!/usr/bin/env bash
# Una versión nueva de principio a fin: sube el número, compila el APK y lo publica en GitHub.
# Se ejecuta en Git Bash de Windows:
#     bash "E:/Port Aliance/herramientas/nueva_version.sh" "Novedades de esta versión"
# Los teléfonos con la app la encuentran con «Buscar actualización».
set -euo pipefail
export MSYS_NO_PATHCONV=1
[ -n "${1:-}" ] || { echo "Uso: nueva_version.sh \"novedades\""; exit 1; }
M="E:/Port Aliance/proyecto/android/AndroidManifest.xml"
CODE=$(grep -o 'android:versionCode="[0-9]*"' "$M" | grep -o '[0-9]*')
NAME=$(grep -o 'android:versionName="[^"]*"' "$M" | cut -d'"' -f2)
NUEVO="${NAME%.*}.$(( ${NAME##*.} + 1 ))"
sed -i "s/android:versionCode=\"$CODE\"/android:versionCode=\"$((CODE + 1))\"/; s/android:versionName=\"$NAME\"/android:versionName=\"$NUEVO\"/" "$M"
echo "== versión $NAME -> $NUEVO"
wsl.exe -d Ubuntu-24.04 -u root bash -c 'tr -d "\r" < "/mnt/e/Port Aliance/herramientas/wsl/paso.sh" | bash' | grep -v "^ya estaba\|^copiado"
[ -f "E:/Port Aliance/apk/mua-android-$NUEVO.apk" ] || { echo "La compilación no produjo el APK: no se publica."; exit 1; }
bash "E:/Port Aliance/herramientas/publicar.sh" "$1"
