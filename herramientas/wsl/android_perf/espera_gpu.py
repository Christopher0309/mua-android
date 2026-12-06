"""gpu_fence_wait.cpp: una espera a la GPU que ya no se despierta sola deja de girar en vacío (la CPU al 100% todo el
cuadro, que calienta el chip y le quita margen térmico a la GPU) y duerme a ratos de 250 us.
    python3 espera_gpu.py /root/mua/mua-recomp/src
Se puede ejecutar más de una vez: no repite cambios ya hechos.
"""
import os
import sys

SRC = sys.argv[1]
P = os.path.join(SRC, "gpu_fence_wait.cpp")


def cambiar(viejo, nuevo, marca):
    t = open(P, encoding="utf-8").read()
    if marca in t:
        print("ya estaba:", marca[:50])
        return
    if t.count(viejo) != 1:
        raise SystemExit(f"el texto a cambiar aparece {t.count(viejo)} veces: {viejo[:70]!r}")
    open(P, "w", encoding="utf-8", newline="\n").write(t.replace(viejo, nuevo))
    print("cambiado:", marca[:50])


# Una espera corta en microsegundos, para las esperas que ya no se despiertan solas.
cambiar("""// Blocks while the word still holds the value read before the guest last re-checked its condition,""",
        """// A wait whose word is not written (the guest waits on something else, or the writer does not wake it) used to go
// back to the guest's own polling: a spin at full speed for the rest of the wait. With the GPU slowed by heat that is
// most frames, and the spinning core heats the chip and takes thermal headroom from the GPU. It naps instead: a
// futex wait of kPollNapUs, so the guest re-checks its condition about 4000 times a second at almost no CPU.
constexpr long kPollNapUs = 250;
std::atomic<uint64_t> g_polling_waits{0};

void NapWhileEqual(const uint32_t* word, uint32_t undesired) {
#if defined(_WIN32)
  WaitOnAddress(const_cast<uint32_t*>(word), &undesired, sizeof(undesired), 1);
#else
  const timespec timeout = {0, kPollNapUs * 1000L};
  syscall(SYS_futex, word, FUTEX_WAIT_PRIVATE, undesired, &timeout, nullptr, 0);
#endif
}

// Blocks while the word still holds the value read before the guest last re-checked its condition,""",
        "constexpr long kPollNapUs = 250;")

cambiar("""    if (current == wait.seen && ++wait.timeouts >= kWaitTimeoutLimit) {
      wait.polling = true;""", """    if (current == wait.seen && ++wait.timeouts >= kWaitTimeoutLimit) {
      wait.polling = true;
      g_polling_waits.fetch_add(1, std::memory_order_relaxed);""", "g_polling_waits.fetch_add(1")

cambiar("""  if (wait.polling) {
    return;
  }""", """  if (wait.polling) {
    const auto nap_start = std::chrono::steady_clock::now();
    NapWhileEqual(wait.word, LoadWord(wait.word));
    mua::AddGuestFrameTime(mua::GuestFrameTime::kFenceWait, std::chrono::steady_clock::now() - nap_start);
    return;
  }""", "NapWhileEqual(wait.word, LoadWord(wait.word));")

# Para el registro (android_perf.cpp la lee cada 10 s).
cambiar("""#endif  // _WIN32 || __linux__""", """namespace mua {
uint64_t GpuPollingWaits() {
  return g_polling_waits.load(std::memory_order_relaxed);
}
}  // namespace mua

#endif  // _WIN32 || __linux__""", "uint64_t GpuPollingWaits()")
