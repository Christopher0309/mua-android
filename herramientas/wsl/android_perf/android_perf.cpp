#include "android_perf.h"

#if defined(__ANDROID__)

#include <dirent.h>
#include <dlfcn.h>
#include <time.h>
#include <unistd.h>

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include <fmt/format.h>

#include <rex/logging.h>

namespace mua {

uint64_t GpuPollingWaits();  // gpu_fence_wait.cpp: GPU waits that stopped being woken and nap instead

namespace {

// android/performance_hint.h is API 33; the app starts on API 29, so the functions are looked up at run time.
struct HintApi {
  void* (*get_manager)() = nullptr;
  void* (*create_session)(void*, const int32_t*, size_t, int64_t) = nullptr;
  int (*update_target)(void*, int64_t) = nullptr;
  int (*report_actual)(void*, int64_t) = nullptr;
};

constexpr int kStartFrame = 120;  // by then the GPU command thread exists
constexpr auto kLogWindow = std::chrono::seconds(10);
constexpr auto kGpuSampleEvery = std::chrono::seconds(1);

// Only the frame pacing thread touches this state.
struct PerfState {
  uint64_t frames = 0;
  bool hint_tried = false;
  HintApi api;
  void* session = nullptr;
  int session_threads = 0;
  int64_t target_ns = 0;
  int32_t gpu_tid = 0;  // "GPU Commands"

  // CPU time each thread really ran (waits excluded), at the previous frame.
  int64_t main_cpu_prev = -1;
  int64_t gpu_cpu_prev = -1;
  int64_t main_cpu_sum = 0;
  int64_t gpu_cpu_sum = 0;

  bool skip_next = true;
  std::chrono::steady_clock::time_point window_start{};
  std::chrono::steady_clock::time_point last_gpu_sample{};
  int64_t work_sum_ns = 0;
  int64_t work_max_ns = 0;
  int work_frames = 0;
  int over_budget = 0;
  int gpu_sum = 0;
  int gpu_max = 0;
  int gpu_samples = 0;
  int clock_sum = 0;
  int clock_samples = 0;
  uint64_t polling_prev = 0;
};
PerfState g_perf;

// A small integer from a sysfs file ("57 %" or "376"), or -1.
int ReadIntFile(const char* path) {
  FILE* f = std::fopen(path, "re");
  if (!f) {
    return -1;
  }
  char buf[32] = {};
  const size_t n = std::fread(buf, 1, sizeof(buf) - 1, f);
  std::fclose(f);
  if (n == 0) {
    return -1;
  }
  char* end = nullptr;
  const long v = std::strtol(buf, &end, 10);
  return end == buf ? -1 : int(v);
}

// The thread ids of this process whose name starts with `name` (names are cut to 15 characters).
std::vector<int32_t> ThreadsNamed(const char* name) {
  std::vector<int32_t> tids;
  DIR* dir = opendir("/proc/self/task");
  if (!dir) {
    return tids;
  }
  while (dirent* e = readdir(dir)) {
    if (e->d_name[0] < '0' || e->d_name[0] > '9') {
      continue;
    }
    char path[64];
    std::snprintf(path, sizeof(path), "/proc/self/task/%s/comm", e->d_name);
    FILE* f = std::fopen(path, "re");
    if (!f) {
      continue;
    }
    char comm[32] = {};
    if (std::fgets(comm, sizeof(comm), f)) {
      comm[std::strcspn(comm, "\n")] = 0;
      if (std::strncmp(comm, name, std::min<size_t>(std::strlen(name), 15)) == 0) {  // "GPU Commands (F8000...)"
        tids.push_back(int32_t(std::atoi(e->d_name)));
      }
    }
    std::fclose(f);
  }
  closedir(dir);
  return tids;
}

// CPU time a thread of this process has run, in ns, or -1. tid 0: the calling thread.
int64_t ThreadCpuNs(int32_t tid) {
  // A thread's CPU clock id, as glibc/bionic make it (MAKE_THREAD_CPUCLOCK(tid, CPUCLOCK_SCHED)).
  const clockid_t id = tid ? clockid_t((~unsigned(tid) << 3) | 6) : CLOCK_THREAD_CPUTIME_ID;
  timespec ts{};
  if (clock_gettime(id, &ts) != 0) {
    return -1;
  }
  return int64_t(ts.tv_sec) * 1000000000LL + ts.tv_nsec;
}

void StartHintSession(int64_t target_ns) {
  PerfState& p = g_perf;
  p.hint_tried = true;
  void* lib = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
  if (!lib) {
    REXLOG_INFO("Perf hint: libandroid.so not available");
    return;
  }
  p.api.get_manager = reinterpret_cast<void* (*)()>(dlsym(lib, "APerformanceHint_getManager"));
  p.api.create_session = reinterpret_cast<void* (*)(void*, const int32_t*, size_t, int64_t)>(
      dlsym(lib, "APerformanceHint_createSession"));
  p.api.update_target = reinterpret_cast<int (*)(void*, int64_t)>(dlsym(lib, "APerformanceHint_updateTargetWorkDuration"));
  p.api.report_actual = reinterpret_cast<int (*)(void*, int64_t)>(dlsym(lib, "APerformanceHint_reportActualWorkDuration"));
  if (!p.api.get_manager || !p.api.create_session || !p.api.update_target || !p.api.report_actual) {
    REXLOG_INFO("Perf hint: not offered by this Android version");
    return;
  }
  void* manager = p.api.get_manager();
  if (!manager) {
    REXLOG_INFO("Perf hint: no manager on this device");
    return;
  }
  std::vector<int32_t> tids{int32_t(gettid())};
  for (int32_t tid : ThreadsNamed("GPU Commands")) {
    tids.push_back(tid);
    p.gpu_tid = tid;
  }
  p.session = p.api.create_session(manager, tids.data(), tids.size(), target_ns);
  if (!p.session) {
    REXLOG_WARN("Perf hint: the system refused the session ({} threads)", tids.size());
    return;
  }
  p.session_threads = int(tids.size());
  p.target_ns = target_ns;
  REXLOG_INFO("Perf hint: on, {} thread(s) (main {}{}), target {:.2f} ms", tids.size(), tids[0],
              tids.size() > 1 ? ", GPU Commands" : ", GPU Commands not found", target_ns / 1e6);
}

void LogDevice(int thermal_status, float thermal_headroom, int rate) {
  PerfState& p = g_perf;
  const int gpu_temp = ReadIntFile("/sys/class/kgsl/kgsl-3d0/temp");           // millidegrees
  const int gpu_cap = ReadIntFile("/sys/class/kgsl/kgsl-3d0/max_clock_mhz");   // lowered by the thermal limit
  const double n = std::max(p.work_frames, 1);
  REXLOG_INFO(
      "Device: thermal status={} headroom={:.2f} | GPU {} MHz avg (cap {} MHz), busy avg {}% max {}%, {} | "
      "CPU per frame: main {:.1f} ms, GPU Commands {:.1f} ms; critical path avg {:.1f} ms max {:.1f} ms, {} of {} "
      "frame(s) over {:.1f} ms | GPU waits napping {} | perf hint {}",
      thermal_status, thermal_headroom, p.clock_samples ? p.clock_sum / p.clock_samples : -1, gpu_cap,
      p.gpu_samples ? p.gpu_sum / p.gpu_samples : -1, p.gpu_samples ? p.gpu_max : -1,
      gpu_temp > 0 ? fmt::format("{:.0f} C", gpu_temp / 1000.0) : std::string("temp unknown"), p.main_cpu_sum / 1e6 / n,
      p.gpu_cpu_sum / 1e6 / n, p.work_sum_ns / 1e6 / n, p.work_max_ns / 1e6, p.over_budget, p.work_frames,
      1000.0 / std::max(rate, 1), GpuPollingWaits() - p.polling_prev, p.session ? fmt::format("on ({} threads)", p.session_threads) : std::string("off"));
  p.work_sum_ns = p.work_max_ns = 0;
  p.work_frames = p.over_budget = 0;
  p.main_cpu_sum = p.gpu_cpu_sum = 0;
  p.gpu_sum = p.gpu_max = p.gpu_samples = 0;
  p.clock_sum = p.clock_samples = 0;
  p.polling_prev = GpuPollingWaits();
}

}  // namespace

void PerfPaused() {
  g_perf.skip_next = true;
}

void PerfFrame(int64_t /*wall_ns*/, int rate, int thermal_status, float thermal_headroom) {
  PerfState& p = g_perf;
  const auto now = std::chrono::steady_clock::now();
  const int64_t target_ns = 1000000000LL / std::max(rate, 1);
  ++p.frames;
  if (!p.hint_tried && p.frames >= kStartFrame) {
    StartHintSession(target_ns);
    if (!p.gpu_tid) {
      const std::vector<int32_t> gpu = ThreadsNamed("GPU Commands");
      p.gpu_tid = gpu.empty() ? 0 : gpu[0];
    }
  }
  // The work the system should plan for: the CPU time of the busier of the two threads in this frame. The wall time
  // from frame to frame is no use: it includes the waits for the GPU and the display, so it always looks like the
  // whole budget and the hint would keep raising the clocks.
  int64_t work_ns = 0;
  {
    const int64_t main_cpu = ThreadCpuNs(0);
    const int64_t gpu_cpu = p.gpu_tid ? ThreadCpuNs(p.gpu_tid) : -1;
    int64_t main_d = 0, gpu_d = 0;
    if (main_cpu >= 0 && p.main_cpu_prev >= 0) main_d = main_cpu - p.main_cpu_prev;
    if (gpu_cpu >= 0 && p.gpu_cpu_prev >= 0) gpu_d = gpu_cpu - p.gpu_cpu_prev;
    p.main_cpu_prev = main_cpu;
    p.gpu_cpu_prev = gpu_cpu;
    work_ns = std::max(main_d, gpu_d);
    if (!p.skip_next && work_ns > 0) {
      p.main_cpu_sum += main_d;
      p.gpu_cpu_sum += gpu_d;
    }
  }
  if (p.window_start == std::chrono::steady_clock::time_point{}) {
    p.window_start = p.last_gpu_sample = now;
  }
  if (p.skip_next) {
    p.skip_next = false;
  } else if (work_ns > 0) {
    if (p.session) {
      if (target_ns != p.target_ns) {
        p.api.update_target(p.session, target_ns);
        p.target_ns = target_ns;
      }
      // A loading frame of several seconds would only teach the system the wrong thing.
      p.api.report_actual(p.session, std::min<int64_t>(work_ns, 4 * target_ns));
    }
    p.work_sum_ns += work_ns;
    p.work_max_ns = std::max(p.work_max_ns, work_ns);
    ++p.work_frames;
    if (work_ns > target_ns) {
      ++p.over_budget;
    }
  }
  if (now - p.last_gpu_sample >= kGpuSampleEvery) {
    p.last_gpu_sample = now;
    const int busy = ReadIntFile("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage");
    if (busy >= 0) {
      p.gpu_sum += busy;
      p.gpu_max = std::max(p.gpu_max, busy);
      ++p.gpu_samples;
    }
    const int mhz = ReadIntFile("/sys/class/kgsl/kgsl-3d0/clock_mhz");
    if (mhz > 0) {
      p.clock_sum += mhz;
      ++p.clock_samples;
    }
  }
  if (now - p.window_start >= kLogWindow) {
    p.window_start = now;
    LogDevice(thermal_status, thermal_headroom, rate);
  }
}

}  // namespace mua

#else

namespace mua {
void PerfFrame(int64_t, int, int, float) {}
void PerfPaused() {}
}  // namespace mua

#endif
