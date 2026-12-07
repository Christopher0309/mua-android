#!/usr/bin/env bash
# Uso: mover.sh <dx> <dy> <segundos> <captura>  — empuja el joystick táctil y captura la pantalla.
ADB=/c/Users/chris/AppData/Local/Android/Sdk/platform-tools/adb.exe
CX=605; CY=775
$ADB shell "input motionevent DOWN $CX $CY; input motionevent MOVE $((CX+$1/2)) $((CY+$2/2)); input motionevent MOVE $((CX+$1)) $((CY+$2)); sleep $3; input motionevent UP $((CX+$1)) $((CY+$2))"
$ADB shell pidof com.portaliance.mua >/dev/null || echo "EL JUEGO SE CERRÓ"
[ -n "$4" ] && $ADB exec-out screencap -p > "C:/Users/chris/AppData/Local/Temp/claude/s/941451703113/scratchpad/$4.png"
