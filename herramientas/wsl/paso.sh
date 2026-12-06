set -e
python3 "/mnt/e/Port Aliance/herramientas/wsl/android_perf/aplicar.py" /root/mua/mua-recomp "/mnt/e/Port Aliance/proyecto/android/cpp/CMakeLists.txt"
python3 "/mnt/e/Port Aliance/herramientas/wsl/android_perf/espera_gpu.py" /root/mua/mua-recomp/src
bash "/mnt/e/Port Aliance/proyecto/android/build_apk.sh" 2>&1 | grep -v "^Note:" | tail -25
grep -i -E "(android_perf|gpu_fence_wait|guest_limiter_sleep).cpp.*(error|warning)" /root/mua/build-apk/native.log | head || true
