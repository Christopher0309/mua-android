"""Añade el modo "60 adaptable" (mua_adaptive_fps) a mua-recomp/src: frame_limiter.h/.cpp y frame_pacing.cpp.
    python3 adaptable.py /root/mua/mua-recomp/src
Se puede ejecutar más de una vez: no repite cambios ya hechos.
"""
import os
import sys

SRC = sys.argv[1]


def cambiar(nombre, viejo, nuevo, marca):
    p = os.path.join(SRC, nombre)
    t = open(p, encoding="utf-8").read()
    if marca in t:
        print("ya estaba:", nombre, marca[:40])
        return
    if t.count(viejo) != 1:
        raise SystemExit(f"{nombre}: el texto a cambiar aparece {t.count(viejo)} veces: {viejo[:60]!r}")
    open(p, "w", encoding="utf-8", newline="\n").write(t.replace(viejo, nuevo))
    print("cambiado:", nombre, marca[:40])


# ---------------------------------------------------------------- frame_limiter.h
cambiar("frame_limiter.h", "void SetHostPaused(bool paused);", """void SetHostPaused(bool paused);

// "60 adaptable" (mua_adaptive_fps): with the option on and 60 chosen, the game drops to 30 while the phone is hot
// or keeps missing frames, and goes back to 60 once it has cooled down. The rate the game runs at now:
int EffectiveFrameRate();
// The phone's thermal status (PowerManager: 0 none .. 6 shutdown) and its headroom (1.0 = throttling, < 0 unknown).
void SetDeviceThermal(int status, float headroom);
// From the game's options hook: where its frame interval lives (options + 24).
void NoteGuestOptions(uint32_t options);
// From the present hook, with guest memory: writes the game's frame interval when the effective rate changed.
void ApplyEffectiveRate(uint8_t* base);""", "int EffectiveFrameRate();")

# ---------------------------------------------------------------- frame_limiter.cpp
cambiar("frame_limiter.cpp", """FrameLimiter g_limiter;
std::mutex g_limiter_mutex;
std::atomic<bool> g_host_paused{false};

}  // namespace
""", """FrameLimiter g_limiter;
std::mutex g_limiter_mutex;
std::atomic<bool> g_host_paused{false};

// ---- 60 adaptable
using namespace std::chrono_literals;
std::atomic<int> g_thermal_status{0};
std::atomic<float> g_thermal_headroom{-1.0f};
std::atomic<int> g_adaptive_rate{0};  // 0: the configured rate

struct AdaptiveState {
  LimiterClock::time_point last_frame{};
  LimiterClock::time_point window_start{};
  LimiterClock::time_point last_switch{};
  int frames = 0;
  int late = 0;
  int bad_windows = 0;   // windows in a row with too many late frames
  int calm_windows = 0;  // windows in a row with the phone cool
  bool for_frames = false;  // the last drop was for late frames, not for heat
  std::chrono::seconds backoff{45};
};
AdaptiveState g_adaptive;  // only the frame pacing thread touches it

constexpr auto kAdaptiveWindow = 2s;
constexpr auto kLateFrame = 20500us;  // a 60 FPS frame that missed the refresh
constexpr auto kLoadingGap = 250ms;   // longer gaps are loading screens or pauses: not counted

void SwitchAdaptive(int rate, LimiterClock::time_point now, const char* why) {
  g_adaptive_rate.store(rate, std::memory_order_release);
  g_adaptive.last_switch = now;
  g_adaptive.bad_windows = 0;
  g_adaptive.calm_windows = 0;
  REXLOG_INFO("Adaptive FPS: {} FPS ({}) | thermal status={} headroom={:.2f}", rate, why,
              g_thermal_status.load(), g_thermal_headroom.load());
}

void UpdateAdaptive(LimiterClock::time_point now) {
  if (!REXCVAR_GET(mua_adaptive_fps) || ConfiguredFrameRate() != 60) {
    g_adaptive_rate.store(0, std::memory_order_release);
    return;
  }
  AdaptiveState& a = g_adaptive;
  if (a.last_frame == LimiterClock::time_point{}) {
    a.last_frame = a.window_start = a.last_switch = now;
    return;
  }
  const auto gap = now - a.last_frame;
  a.last_frame = now;
  if (gap > kLoadingGap) {
    a.window_start = now;
    a.frames = a.late = 0;
    return;
  }
  ++a.frames;
  if (gap > kLateFrame) ++a.late;
  if (now - a.window_start < kAdaptiveWindow) return;

  const bool at_60 = g_adaptive_rate.load(std::memory_order_acquire) != 30;
  const int status = g_thermal_status.load();
  const float headroom = g_thermal_headroom.load();
  const bool hot = status >= 2 || headroom >= 0.95f;
  const bool cool = status <= 1 && headroom < 0.80f;  // unknown headroom (< 0) counts as cool
  const bool missing = at_60 && a.frames > 0 && a.late * 5 >= a.frames;  // 20% or more late
  const int frames = a.frames, late = a.late;
  a.bad_windows = missing ? a.bad_windows + 1 : 0;
  a.calm_windows = cool ? a.calm_windows + 1 : 0;
  a.window_start = now;
  a.frames = a.late = 0;

  const auto since = now - a.last_switch;
  if (at_60) {
    if (since < 10s) return;
    if (hot) {
      a.for_frames = false;
      SwitchAdaptive(30, now, "hot");
    } else if (a.bad_windows >= 3) {
      // Back at 60 and missing frames again soon: wait longer before the next try (up to 5 minutes).
      a.backoff = since < 60s ? std::min<std::chrono::seconds>(a.backoff * 2, 300s) : 45s;
      a.for_frames = true;
      REXLOG_INFO("Adaptive FPS: {} of {} frames late in the last window", late, frames);
      SwitchAdaptive(30, now, "late frames");
    }
  } else {
    const auto wait = a.for_frames ? std::chrono::duration_cast<LimiterClock::duration>(a.backoff)
                                   : std::chrono::duration_cast<LimiterClock::duration>(30s);
    if (since >= wait && a.calm_windows >= 5) {
      SwitchAdaptive(60, now, "cool again");
    }
  }
}

}  // namespace

int EffectiveFrameRate() {
  const int rate = g_adaptive_rate.load(std::memory_order_acquire);
  return rate ? rate : ConfiguredFrameRate();
}

void SetDeviceThermal(int status, float headroom) {
  g_thermal_status.store(status);
  g_thermal_headroom.store(headroom);
}
""", "struct AdaptiveState")

cambiar("frame_limiter.cpp", """  std::optional<LimiterClock::time_point> deadline;
  {
    std::lock_guard lock(g_limiter_mutex);
    deadline = g_limiter.Next(ProjectLimiterRate(ConfiguredFrameRate(), RuntimeFramePolicy()), LimiterClock::now());
  }""", """  std::optional<LimiterClock::time_point> deadline;
  {
    std::lock_guard lock(g_limiter_mutex);
    const auto now = LimiterClock::now();
    UpdateAdaptive(now);
    deadline = g_limiter.Next(ProjectLimiterRate(EffectiveFrameRate(), RuntimeFramePolicy()), now);
  }""", "UpdateAdaptive(now);")

cambiar("frame_limiter.cpp", """  return PresentModeFor(ConfiguredFrameRate(), RuntimeFramePolicy()) == PresentMode::kImmediate""",
        """  return PresentModeFor(EffectiveFrameRate(), RuntimeFramePolicy()) == PresentMode::kImmediate""",
        "PresentModeFor(EffectiveFrameRate()")

cambiar("frame_limiter.cpp", """  ctx.r3.u32 = mua::PresentArgument(ctx.r3.u32);""", """  mua::ApplyEffectiveRate(base);
  ctx.r3.u32 = mua::PresentArgument(ctx.r3.u32);""", "mua::ApplyEffectiveRate(base);")

cambiar("frame_limiter.cpp", """#include "settings.h"
""", """#include "settings.h"

REXCVAR_DEFINE_BOOL(mua_adaptive_fps, false, "Marvel Ultimate Alliance",
                    "With 60 FPS: drop to 30 while the device is hot or keeps missing frames, back to 60 when it cools");
""", "REXCVAR_DEFINE_BOOL(mua_adaptive_fps")

# ---------------------------------------------------------------- frame_pacing.cpp
cambiar("frame_pacing.cpp", """constexpr uint32_t kGameFrameIntervalOffset = 24;
""", """constexpr uint32_t kGameFrameIntervalOffset = 24;
std::atomic<uint32_t> g_guest_options{0};
std::atomic<int> g_applied_rate{0};
""", "g_guest_options")

cambiar("frame_pacing.cpp", """  mua::StoreBE32(base, options + kGameFrameIntervalOffset, std::bit_cast<uint32_t>(interval));
""", """  mua::StoreBE32(base, options + kGameFrameIntervalOffset, std::bit_cast<uint32_t>(interval));
  mua::NoteGuestOptions(options);
""", "mua::NoteGuestOptions(options);")

cambiar("frame_pacing.cpp", """namespace mua {

void CountPresentForDiagnostics() {""", """namespace mua {

void NoteGuestOptions(uint32_t options) {
  g_applied_rate.store(ConfiguredFrameRate());
  g_guest_options.store(options);
}

void ApplyEffectiveRate(uint8_t* base) {
  const uint32_t options = g_guest_options.load();
  const FramePolicy& policy = RuntimeFramePolicy();
  if (!options || policy.host_limiter) {
    return;
  }
  const int rate = EffectiveFrameRate();
  if (g_applied_rate.exchange(rate) == rate) {
    return;
  }
  const float interval = GameFrameInterval(GameMaxFpsFor(rate, policy));
  StoreBE32(base, options + kGameFrameIntervalOffset, std::bit_cast<uint32_t>(interval));
  REXLOG_INFO("Adaptive FPS: game interval {:.6f} s for {} FPS", interval, rate);
}

void CountPresentForDiagnostics() {""", "void ApplyEffectiveRate(uint8_t* base) {")
