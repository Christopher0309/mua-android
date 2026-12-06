param(
    [ValidateSet('instalar', 'juego', 'abrir', 'logs', 'captura', 'todo')]
    [string]$Accion = 'todo',
    [string]$Apk = ''
)
# Prueba en el teléfono por USB (depuración USB activada).
#   instalar  instala el APK más nuevo de E:\Port Aliance\apk
#   juego     copia E:\Port Aliance\extraido\mua1 al teléfono (solo la primera vez, ~5.9 GB)
#   abrir     abre la app y guarda el logcat en E:\Port Aliance\logs
#   logs      descarga el log del juego y el logcat
#   captura   captura la pantalla del teléfono
$ErrorActionPreference = 'Stop'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$pkg = 'com.portaliance.mua'
$remoto = "/sdcard/Android/data/$pkg/files"
$logs = 'E:\Port Aliance\logs'
New-Item -ItemType Directory -Force $logs | Out-Null

$dispositivos = & $adb devices | Select-String "`tdevice$"
if (-not $dispositivos) { throw 'No hay teléfono conectado (o falta aceptar la depuración USB en la pantalla).' }
"Teléfono: $(& $adb shell getprop ro.product.model) | Android $(& $adb shell getprop ro.build.version.release) | $(& $adb shell getprop ro.soc.model)"

function Instalar {
    $f = if ($Apk) { Get-Item $Apk } else { Get-ChildItem 'E:\Port Aliance\apk\*.apk' | Sort-Object LastWriteTime | Select-Object -Last 1 }
    "Instalando $($f.Name)..."
    & $adb install -r -g $f.FullName
}
function Juego {
    $hay = & $adb shell "ls $remoto/game/mua1/default.xex 2>/dev/null"
    if ($hay) { 'El juego ya está en el teléfono.'; return }
    & $adb shell "mkdir -p $remoto/game"
    'Copiando el juego (5.9 GB, unos minutos)...'
    & $adb push 'E:\Port Aliance\extraido\mua1' "$remoto/game/"
    # adb deja los archivos como shell:ext_data_rw 770 y la app no está en ese grupo: sin esto no ve el juego.
    & $adb shell "chmod -R a+rwX $remoto/game"
}
function Abrir {
    & $adb logcat -c
    & $adb shell am force-stop $pkg
    & $adb shell am start -n "$pkg/.MuaActivity" | Out-Null
    'App abierta. Espera unos segundos y usa: telefono.ps1 logs / captura'
}
function Logs {
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    & $adb logcat -d -v time > "$logs\logcat-$stamp.txt"
    & $adb shell "ls $remoto/home/logs/ $remoto/user_data/logs/ 2>/dev/null"
    & $adb pull "$remoto/home/logs" "$logs\juego-$stamp" 2>$null | Out-Null
    & $adb pull "$remoto/user_data/logs" "$logs\juego-$stamp" 2>$null | Out-Null
    "Logs en $logs (logcat-$stamp.txt, juego-$stamp)"
}
function Captura {
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    & $adb shell screencap -p /sdcard/mua_cap.png
    & $adb pull /sdcard/mua_cap.png "E:\Port Aliance\capturas\tel-$stamp.png" | Out-Null
    "E:\Port Aliance\capturas\tel-$stamp.png"
}
switch ($Accion) {
    'instalar' { Instalar }
    'juego' { Juego }
    'abrir' { Abrir }
    'logs' { Logs }
    'captura' { Captura }
    'todo' { Instalar; Juego; Abrir }
}
