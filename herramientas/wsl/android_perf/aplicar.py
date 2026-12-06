"""Copia android_perf.h/.cpp a mua-recomp/src y lo conecta a PaceGuestFrame y a las listas de fuentes.
    python3 aplicar.py /root/mua/mua-recomp /root/mua/proyecto/android/cpp/CMakeLists.txt
Se puede ejecutar más de una vez: no repite cambios ya hechos.
"""
import os
import shutil
import sys

MUA = sys.argv[1]
ANDROID_CMAKE = sys.argv[2]
AQUI = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(MUA, "src")

for f in ("android_perf.h", "android_perf.cpp", "guest_limiter_sleep.cpp", "guest_shadows.cpp"):
    shutil.copyfile(os.path.join(AQUI, f), os.path.join(SRC, f))
    print("copiado:", f)


def cambiar(ruta, viejo, nuevo, marca):
    t = open(ruta, encoding="utf-8").read()
    if marca in t:
        print("ya estaba:", os.path.basename(ruta), marca[:40])
        return
    if t.count(viejo) != 1:
        raise SystemExit(f"{ruta}: el texto a cambiar aparece {t.count(viejo)} veces: {viejo[:60]!r}")
    open(ruta, "w", encoding="utf-8", newline="\n").write(t.replace(viejo, nuevo))
    print("cambiado:", os.path.basename(ruta), marca[:40])


fl = os.path.join(SRC, "frame_limiter.cpp")
cambiar(fl, '#include "frame_limiter.h"\n', '#include "frame_limiter.h"\n\n#include "android_perf.h"\n',
        '#include "android_perf.h"')

cambiar(fl, """void PaceGuestFrame() {
  if (g_host_paused.load(std::memory_order_acquire)) {
    while (g_host_paused.load(std::memory_order_acquire)) {
      std::this_thread::sleep_for(std::chrono::milliseconds(50));
    }
    std::lock_guard lock(g_limiter_mutex);
    g_limiter = FrameLimiter{};  // the paused time is never caught up
  }
  std::optional<LimiterClock::time_point> deadline;""", """// End of the previous frame's wait: from there to the next PaceGuestFrame is the main thread's work for a frame.
LimiterClock::time_point g_frame_end{};

void PaceGuestFrame() {
  if (g_host_paused.load(std::memory_order_acquire)) {
    while (g_host_paused.load(std::memory_order_acquire)) {
      std::this_thread::sleep_for(std::chrono::milliseconds(50));
    }
    std::lock_guard lock(g_limiter_mutex);
    g_limiter = FrameLimiter{};  // the paused time is never caught up
    PerfPaused();
  }
  {
    const auto start = LimiterClock::now();
    const int64_t work_ns = g_frame_end == LimiterClock::time_point{}
                                ? 0
                                : std::chrono::duration_cast<std::chrono::nanoseconds>(start - g_frame_end).count();
    PerfFrame(work_ns, EffectiveFrameRate(), g_thermal_status.load(), g_thermal_headroom.load());
  }
  std::optional<LimiterClock::time_point> deadline;""", "LimiterClock::time_point g_frame_end{};")

cambiar(fl, """    WaitUntil(*deadline);
    AddGuestFrameTime(GuestFrameTime::kLimiterWait, LimiterClock::now() - wait_start);
  }
}""", """    WaitUntil(*deadline);
    AddGuestFrameTime(GuestFrameTime::kLimiterWait, LimiterClock::now() - wait_start);
  }
  g_frame_end = LimiterClock::now();
}""", "g_frame_end = LimiterClock::now();")

# Listas de fuentes: el CMakeLists de MUA y el de la app Android.
cambiar(os.path.join(MUA, "CMakeLists.txt"), "    src/frame_limiter.cpp\n",
        "    src/frame_limiter.cpp\n    src/android_perf.cpp\n", "src/android_perf.cpp")
cambiar(ANDROID_CMAKE, "frame_limiter.cpp frame_pacing.cpp", "frame_limiter.cpp android_perf.cpp frame_pacing.cpp",
        "android_perf.cpp")

# El limitador propio del juego duerme en vez de girar (guest_limiter_sleep.cpp).
cambiar(os.path.join(MUA, "CMakeLists.txt"), "    src/android_perf.cpp\n",
        "    src/android_perf.cpp\n    src/guest_limiter_sleep.cpp\n", "src/guest_limiter_sleep.cpp")
cambiar(ANDROID_CMAKE, "android_perf.cpp frame_pacing.cpp", "android_perf.cpp guest_limiter_sleep.cpp frame_pacing.cpp",
        "guest_limiter_sleep.cpp")

# Calidad de sombras: limita las luces que proyectan sombra (guest_shadows.cpp).
cambiar(os.path.join(MUA, "CMakeLists.txt"), "    src/guest_limiter_sleep.cpp\n",
        "    src/guest_limiter_sleep.cpp\n    src/guest_shadows.cpp\n", "src/guest_shadows.cpp")
cambiar(ANDROID_CMAKE, "guest_limiter_sleep.cpp frame_pacing.cpp", "guest_limiter_sleep.cpp guest_shadows.cpp frame_pacing.cpp",
        "guest_shadows.cpp")
