#pragma once

#include <cstdint>

namespace mua {

// Android, once per guest frame from the frame pacing (PaceGuestFrame):
// - Performance Hint (ADPF, Android 13+): tells the system how long the main game thread and the GPU command thread
//   took for the frame against the target (1 s / rate), so it raises the CPU clocks just enough to hold the rate
//   instead of guessing; with headroom it lowers them, which saves heat.
// - Every 10 s a "Device:" log line: thermal status, battery temperature, GPU busy and the main thread's work per frame,
//   so a test log shows why the frame rate fell.
// work_ns: time the main thread spent on this frame (from the end of the previous wait to now).
// Elsewhere it does nothing.
void PerfFrame(int64_t work_ns, int rate, int thermal_status, float thermal_headroom);

// After a pause (app in the background, port menu): the next frame's time is not a work time.
void PerfPaused();

}  // namespace mua
