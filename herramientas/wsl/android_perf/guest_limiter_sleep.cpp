// The game's own frame limiter sleeps instead of spinning.
//
// Marvel: Ultimate Alliance paces its main loop (sub_82111BA8) itself: at the end of a frame it re-reads its clock
// until its max_fps interval (options + 24, 1/60 s in 60 mode) has passed since the frame began (options + 28):
//
//   loc_82111DA4:  do { now = clock->Elapsed(); } while (now - frame_start < interval);
//
// The Xbox 360 had cores to spare; on a phone that loop keeps one big core at 100% for the whole spare part of
// every frame (measured with simpleperf on the S25 Ultra: 55% of the main thread in this loop and clock_gettime).
// The heat it makes takes thermal headroom from the GPU. A second loop at loc_82111C3C waits the same way for a
// fixed delay (options + 16) to reach the time held in f31.
//
// The clock read is a virtual call to sub_82343450 (seconds as a float). This hook lets every caller through
// unchanged, and only when the call comes from one of those two loops (its return address) and the wait has more
// than a moment left, it sleeps until shortly before the end before reading the clock. The game's loop then sees the
// time nearly reached and spins for the last ~0.3 ms only, so its timing is the same as before.

#include <algorithm>
#include <bit>
#include <chrono>
#include <cstdint>

#include <rex/hook.h>
#include <rex/ppc.h>

#include "frame_limiter.h"
#include "guest_frame_counters.h"
#include "guest_map.h"
#include "save_diagnostics.h"

#if defined(MUA_RUNTIME_MUA1)

namespace {

constexpr uint32_t kFrameLimiterLoopReturn = 0x82111DBC;  // bctrl in loc_82111DA4: frame interval wait
constexpr uint32_t kFixedDelayLoopReturn = 0x82111C54;    // bctrl in loc_82111C3C: fixed delay wait
constexpr uint32_t kFrameIntervalOffset = 24;
constexpr uint32_t kFrameStartOffset = 28;

// Left to the game's own loop: enough for a sleep that wakes a little late.
constexpr double kSpinTailSeconds = 0.0003;
// A wait longer than this is not a frame wait (a broken interval): left to the game as it was.
constexpr double kLongestSleepSeconds = 0.1;

void SleepFor(double seconds) {
  const auto start = mua::LimiterClock::now();
  mua::WaitUntil(start + std::chrono::duration_cast<mua::LimiterClock::duration>(
                             std::chrono::duration<double>(seconds)));
  mua::AddGuestFrameTime(mua::GuestFrameTime::kLimiterWait, mua::LimiterClock::now() - start);
}

}  // namespace

REX_EXTERN(__imp__sub_82343450);
REX_HOOK_RAW(sub_82343450) {
  const uint32_t site = uint32_t(ctx.lr);
  if (site != kFrameLimiterLoopReturn && site != kFixedDelayLoopReturn) {
    __imp__sub_82343450(ctx, base);
    return;
  }
  const uint64_t clock = ctx.r3.u64;
  const uint64_t paused_flag = ctx.r4.u64;
  __imp__sub_82343450(ctx, base);
  const double now = ctx.f1.f64;

  // The time the loop waits for, as the guest computes it (floats in guest memory, registers kept across the call).
  double left = 0.0;
  if (site == kFrameLimiterLoopReturn) {
    const uint32_t options = ctx.r31.u32;
    const double interval = std::bit_cast<float>(mua::LoadBE32(base, options + kFrameIntervalOffset));
    const double start = std::bit_cast<float>(mua::LoadBE32(base, options + kFrameStartOffset));
    left = interval - (now - start);
  } else {
    left = ctx.f31.f64 - now;
  }
  if (left <= kSpinTailSeconds * 2 || left > kLongestSleepSeconds) {
    return;
  }
  SleepFor(left - kSpinTailSeconds);
  // Read the clock again, as the loop would have: the same call with the same arguments.
  ctx.r3.u64 = clock;
  ctx.r4.u64 = paused_flag;
  ctx.lr = site;
  __imp__sub_82343450(ctx, base);
}

#endif  // MUA_RUNTIME_MUA1
