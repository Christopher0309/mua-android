#!/usr/bin/env bash
# Ejecuta la versión de prueba en WSL (ventana vía WSLg). Uso: run_pc.sh [segundos]
set -uo pipefail
SECS=${1:-90}
B=/root/mua/build-pc
D=/root/mua/run-pc
mkdir -p "$D/game" "$D/user_data" "$D/cache" "$D/home"
if [ ! -f "$D/game/mua1/default.xex" ]; then
  echo "copiando juego..."; rsync -a "/mnt/e/Port Aliance/extraido/mua1/" "$D/game/mua1/"
fi
for lib in librexruntime.so librexgpu-xenos.so libSDL3.so; do
  f=$(find /root/mua/rexglue-mua/out/linux-amd64 "$B" -maxdepth 1 -name "$lib*" -type f -newer /root/mua/rexglue-mua/CMakeLists.txt 2>/dev/null | head -1)
  [ -n "$f" ] && cp "$f" "$B/" || echo "no encontré $lib"
done
export HOME="$D/home" DISPLAY=${DISPLAY:-:0} WAYLAND_DISPLAY=${WAYLAND_DISPLAY:-wayland-0} XDG_RUNTIME_DIR=/mnt/wslg/runtime-dir
cd "$B"
LD_LIBRARY_PATH="$B" timeout -s INT "$SECS" ./mua_pc_test \
  --mua_games_root="$D/game" --game_data_root="$D/game/mua1" \
  --user_data_root="$D/user_data" --cache_root="$D/cache" \
  --gpu_plugin=xenos --log_level=debug --log_flush_interval=1 --log_file="$D/run.log" \
  > "$D/stdout.log" 2>&1
echo "salida: $?"
tail -5 "$D/stdout.log"
