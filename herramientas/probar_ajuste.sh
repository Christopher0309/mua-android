#!/usr/bin/env bash
# Uso: probar_ajuste.sh <antialias> <texturas> <sombras> <nombre>  — cambia los ajustes, reinicia el juego y captura.
# La captura se guarda en $CAPTURAS (por defecto, la carpeta actual).
export MSYS_NO_PATHCONV=1
ADB="${ADB:-$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe}"
P=com.portaliance.mua
"$ADB" shell am force-stop $P
"$ADB" shell "run-as $P sed -i -e 's|name=\"antialias\">[^<]*<|name=\"antialias\">$1<|' -e 's|name=\"texturas\">[^<]*<|name=\"texturas\">$2<|' -e 's|name=\"sombras\">[^<]*<|name=\"sombras\">$3<|' shared_prefs/ajustes.xml"
"$ADB" logcat -c
"$ADB" shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep ${5:-45}
"$ADB" logcat -d | grep -o "mua_shadow_lights=[-0-9]*" | tail -1
"$ADB" exec-out screencap -p > "${CAPTURAS:-.}/prueba_$4.png"
