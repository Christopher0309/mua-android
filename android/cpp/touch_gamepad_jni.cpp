// Puentes JNI de la app Android (libmain.so):
//  * mando táctil (TouchControlsView.java) -> dispositivo táctil del SDK de ReXGlue (usuario 0).
//    Botones en bits XInput, sticks -32768..32767 y gatillos 0..255.
//  * pausa del juego (MuaActivity.java) en segundo plano o con el menú del port abierto.
#include <condition_variable>
#include <cstdint>
#include <jni.h>
#include <mutex>
#include <thread>

#include <rex/input/sdl/sdl_input_driver.h>

#include "cheats.h"
#include "frame_limiter.h"

extern "C" JNIEXPORT void JNICALL Java_com_portaliance_mua_TouchControlsView_nativeSetTouchState(
    JNIEnv*, jclass, jint buttons, jint left_x, jint left_y, jint right_x, jint right_y, jint left_trigger,
    jint right_trigger) {
  rex_sdl_set_touch_gamepad_state(static_cast<uint16_t>(buttons), static_cast<int16_t>(left_x),
                                  static_cast<int16_t>(left_y), static_cast<int16_t>(right_x),
                                  static_cast<int16_t>(right_y), static_cast<uint8_t>(left_trigger),
                                  static_cast<uint8_t>(right_trigger));
}

namespace {

// AudioSystem::Pause() espera a que su hilo llegue a una barrera: nunca en el hilo de interfaz de Android (ANR).
// Un hilo propio aplica siempre el último estado pedido.
std::mutex g_pause_mutex;
std::condition_variable g_pause_cv;
bool g_pause_wanted = false;
bool g_pause_pending = false;

void PauseWorker() {
  std::unique_lock lock(g_pause_mutex);
  for (;;) {
    g_pause_cv.wait(lock, [] { return g_pause_pending; });
    g_pause_pending = false;
    const bool wanted = g_pause_wanted;
    lock.unlock();
    mua::SetHostPaused(wanted);
    lock.lock();
  }
}

}  // namespace

// Trucos del port (cheats.cpp) desde el panel de ajustes: se aplican a la sesión, al instante.
extern "C" JNIEXPORT void JNICALL Java_com_portaliance_mua_MuaActivity_nativeSetCheats(JNIEnv*, jclass, jboolean vida,
                                                                                       jboolean energia,
                                                                                       jint creditos,
                                                                                       jboolean turbo) {
  using namespace mua::cheats;
  if (Enabled(Cheat::Health) != (vida == JNI_TRUE)) ToggleForSession(Cheat::Health);
  if (Enabled(Cheat::Energy) != (energia == JNI_TRUE)) ToggleForSession(Cheat::Energy);
  const CoinMultiplier quiero = ParseCoinMultiplier(creditos);
  for (int i = 0; i < 4 && Multiplier() != quiero; ++i) CycleMultiplierForSession();
  if (Turbo() != (turbo == JNI_TRUE)) ToggleTurboForSession();
}

// Estado térmico del teléfono para el modo "60 adaptable" (MuaActivity.java lo manda cada 2 s).
extern "C" JNIEXPORT void JNICALL Java_com_portaliance_mua_MuaActivity_nativeSetThermal(JNIEnv*, jclass,
                                                                                        jint status,
                                                                                        jfloat headroom) {
  mua::SetDeviceThermal(status, headroom);
}

extern "C" JNIEXPORT void JNICALL Java_com_portaliance_mua_MuaActivity_nativeSetPaused(JNIEnv*, jclass,
                                                                                       jboolean paused) {
  static std::once_flag started;
  std::call_once(started, [] { std::thread(PauseWorker).detach(); });
  {
    std::lock_guard lock(g_pause_mutex);
    g_pause_wanted = paused == JNI_TRUE;
    g_pause_pending = true;
  }
  g_pause_cv.notify_one();
}
