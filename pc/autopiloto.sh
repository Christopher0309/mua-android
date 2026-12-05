#!/usr/bin/env bash
# Prueba automática en la PC: arranca el juego sin intro, avanza por los menús con teclas
# y toma capturas en E:\Port Aliance\capturas\auto-NN.png.
#   autopiloto.sh [pasos] [segundos_entre_pasos] [tecla] [pasos_con_tecla]
# Después de "pasos_con_tecla" solo toma capturas (para no abrir el menú de pausa en el gameplay).
set -uo pipefail
PASOS=${1:-30}
ESPERA=${2:-5}
TECLA=${3:-Return}
CON_TECLA=${4:-$PASOS}
B=/root/mua/build-pc
D=/root/mua/run-pc
PS=/mnt/c/Windows/System32/WindowsPowerShell/v1.0/powershell.exe
CAP='E:\Port Aliance\herramientas\captura.ps1'
mkdir -p "$D/game" "$D/user_data" "$D/cache" "$D/home" "/mnt/e/Port Aliance/capturas"
rm -f /mnt/e/Port\ Aliance/capturas/auto-*.png "$D/run.log"
[ -f "$D/game/mua1/default.xex" ] || rsync -a "/mnt/e/Port Aliance/extraido/mua1/" "$D/game/mua1/"
for lib in librexruntime.so librexgpu-xenos.so; do cp /root/mua/rexglue-mua/out/linux-amd64/$lib "$B/"; done
cp /root/mua/mua-recomp/config/marvel_ultimate_alliance.toml "$B/"
export HOME="$D/home" DISPLAY=${DISPLAY:-:0} XDG_RUNTIME_DIR=/mnt/wslg/runtime-dir
cd "$B"
LD_LIBRARY_PATH="$B" SDL_VIDEO_DRIVER=x11 ./mua_pc_test \
  --mua_games_root="$D/game" --game_data_root="$D/game/mua1" \
  --user_data_root="$D/user_data" --cache_root="$D/cache" \
  --mua_skip_intro=true --fullscreen=false --window_width=960 --window_height=540 \
  --log_level=info --log_flush_interval=1 --log_file="$D/run.log" ${MUA_EXTRA:-} > "$D/stdout.log" 2>&1 &
PID=$!
for i in $(seq 1 60); do WIN=$(xdotool search --name "Marvel" 2>/dev/null | head -1); [ -n "$WIN" ] && break; sleep 1; done
echo "ventana: ${WIN:-ninguna}"
sleep 8
for n in $(seq -w 1 "$PASOS"); do
  kill -0 $PID 2>/dev/null || { echo "el juego terminó (paso $n)"; break; }
  "$PS" -NoProfile -ExecutionPolicy Bypass -File "$CAP" -Salida "E:\\Port Aliance\\capturas\\auto-$n.png" -Ancho 960 >/dev/null 2>&1
  # TECLA puede ser una secuencia separada por comas (una por paso; "-" = no pulsar nada).
  if [[ "$TECLA" == *,* ]]; then
    K=$(echo "$TECLA" | cut -d, -f"$((10#$n))")
  elif [ "$((10#$n))" -le "$CON_TECLA" ]; then
    K=$TECLA
  else
    K=-
  fi
  if [ -n "$K" ] && [ "$K" != "-" ]; then
    xdotool windowactivate --sync "$WIN" 2>/dev/null; xdotool key --delay 120 --window "$WIN" $K
  fi
  echo "paso $n: $(grep -c . "$D/run.log") líneas de log, título: $(xdotool getwindowname "$WIN" 2>/dev/null)"
  sleep "$ESPERA"
done
kill -INT $PID 2>/dev/null; sleep 2; kill -9 $PID 2>/dev/null
grep -iE "error|fatal|unregistered|missing_func|crash" "$D/run.log" | head -20
