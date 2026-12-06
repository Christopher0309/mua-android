# Marvel Ultimate Alliance - Android arm64.
#
# Compila el runtime de ReXGlue (rexglue-mua: v0.10.0 + parches MUA + capa Android), el plugin
# de GPU Xenos/Vulkan, SDL3 y, cuando MUA_WITH_GAME=ON, el código recompilado del juego.
#
#   cmake -S android/cpp -B build -G Ninja \
#     -DCMAKE_TOOLCHAIN_FILE=$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake \
#     -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_shared \
#     -DCMAKE_BUILD_TYPE=Release -DREXSDK_DIR=/root/mua/rexglue-mua

cmake_minimum_required(VERSION 3.25)
project(mua_android LANGUAGES C CXX)

set(REXSDK_DIR "/root/mua/rexglue-mua" CACHE PATH "ReXGlue con parches MUA y capa Android")

set(CMAKE_CXX_STANDARD 23)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(ANDROID)
    # Base ARM igual a los ports de referencia: atomics LSE, TLS nativo y páginas de 16 KB (Android 15+).
    set(REXGLUE_ANDROID_MARCH "armv8.2-a" CACHE STRING "" FORCE)
    string(APPEND CMAKE_C_FLAGS " -march=armv8.2-a -fno-emulated-tls")
    string(APPEND CMAKE_CXX_FLAGS " -march=armv8.2-a -fno-emulated-tls")
    string(APPEND CMAKE_SHARED_LINKER_FLAGS " -Wl,-z,max-page-size=16384 -Wl,-Bsymbolic-functions")
else()
    # Compilación de prueba en la PC (Linux x86-64 en WSL): el mismo código, para depurar sin el teléfono.
    string(APPEND CMAKE_C_FLAGS " -march=x86-64-v2")
    string(APPEND CMAKE_CXX_FLAGS " -march=x86-64-v2")
endif()

set(REXGLUE_USE_VULKAN ON CACHE BOOL "" FORCE)
set(REXGLUE_USE_D3D12 OFF CACHE BOOL "" FORCE)
set(REXGLUE_ENABLE_TRACY OFF CACHE BOOL "" FORCE)
set(REXGLUE_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(REXGLUE_VERSION_OVERRIDE "0.10.0-mua-android" CACHE STRING "" FORCE)
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)

add_subdirectory("${REXSDK_DIR}" rexglue-sdk)

option(MUA_WITH_GAME "Compilar libmain.so con el juego" ON)
if(NOT MUA_WITH_GAME)
    return()
endif()

# ---------------------------------------------------------------------------
# Código de MUA (saulob/marvel-ultimate-alliance-bundle-recompiled) y launcher TRG
# ---------------------------------------------------------------------------
set(MUA_DIR "/root/mua/mua-recomp" CACHE PATH "Checkout del port de PC de MUA")
set(MUA_TRG_DIR "/root/mua/trg-launcher-mua" CACHE PATH "TRG launcher con los parches de MUA")
set(MUA_MODULE_KEY "mua1" CACHE STRING "Juego: mua1, mua1-gold o mua2")
set(MUA_GEN_DIR "${MUA_DIR}/generated/${MUA_MODULE_KEY}")
if(NOT EXISTS "${MUA_GEN_DIR}/sources.cmake")
    message(FATAL_ERROR "Falta ${MUA_GEN_DIR}: ejecuta el codegen primero")
endif()

# El launcher dibuja dentro del frame de ImGui del runtime: usa el ImGui de rexruntime.
add_library(mua_imgui INTERFACE)
target_link_libraries(mua_imgui INTERFACE rex::runtime)
set(TRG_LAUNCHER_IMGUI_TARGET mua_imgui CACHE STRING "" FORCE)
set(TRG_LAUNCHER_STANDALONE OFF CACHE BOOL "" FORCE)
set(TRG_LAUNCHER_BUILD_DEMO OFF CACHE BOOL "" FORCE)
set(TRG_LAUNCHER_FETCH_DEPS OFF CACHE BOOL "" FORCE)
add_subdirectory("${MUA_TRG_DIR}" trg-launcher)
set_target_properties(trg_launcher PROPERTIES CXX_STANDARD 17)
# rexruntime enlaza ImGui de forma privada: sus encabezados no se propagan solos.
target_include_directories(trg_launcher PUBLIC $<TARGET_PROPERTY:imgui,INTERFACE_INCLUDE_DIRECTORIES>)
get_directory_property(MUA_TRG_VERSION DIRECTORY "${MUA_TRG_DIR}" DEFINITION PROJECT_VERSION)

# Las mismas listas que el CMakeLists.txt de MUA (host + hooks del juego).
set(MUA_HOST_SOURCES
    main.cpp achievements_overlay.cpp active_log.cpp crash_report.cpp diagnostics.cpp disc_identity.cpp
    dlss_support.cpp game_definition.cpp game_files.cpp game_install.cpp game_library.cpp game_profile.cpp
    graphics_adapters.cpp font_atlas_hd.cpp frame_counter.cpp frame_wait.cpp game_data.cpp guest_functions.cpp
    hd_text.cpp hd_text_vfs.cpp language.cpp language_pack.cpp igb_image.cpp imgui_gamepad.cpp input_summary.cpp launcher.cpp
    launcher_achievements.cpp log_filter.cpp log_path.cpp modal_dialog.cpp platform.cpp port_version.cpp
    recomp_image.cpp session_log.cpp settings.cpp shader_storage_repair.cpp system_info.cpp update_config.cpp
    updater/github_release.cpp updater/json.cpp updater/sha256.cpp updater/third_party/miniz/miniz.c
    updater/update_controller.cpp updater/update_job.cpp updater/update_paths.cpp updater/update_platform.cpp
    updater/update_ui.cpp updater/update_zip.cpp updater/version.cpp user_data.cpp window_host.cpp
    xex_identity.cpp xmlb.cpp zip_overlay.cpp hang_watchdog.cpp)
set(MUA_RUNTIME_SOURCES
    alchemy_native.cpp aspect_render.cpp audio_mixer_priority.cpp audio_pcm_firewall.cpp cheat_menu.cpp
    cheats.cpp crt_native.cpp d3d_state_filter.cpp frame_limiter.cpp android_perf.cpp guest_limiter_sleep.cpp guest_shadows.cpp frame_pacing.cpp gpu_fence_wait.cpp
    guest_atomics.cpp guest_hook_report.cpp guest_semaphore.cpp indirect_tail_calls.cpp main_menu.cpp
    main_menu_mua2.cpp player_name_hooks.cpp save_diagnostics.cpp skip_intro.cpp sound_stream_ring.cpp
    swap_hooks.cpp xaudio_worker_barrier.cpp)
list(TRANSFORM MUA_HOST_SOURCES PREPEND "${MUA_DIR}/src/")
list(TRANSFORM MUA_RUNTIME_SOURCES PREPEND "${MUA_DIR}/src/")
set_source_files_properties("${MUA_DIR}/src/updater/third_party/miniz/miniz.c" PROPERTIES COMPILE_OPTIONS "-w")

string(TOUPPER "${MUA_MODULE_KEY}" MUA_ID)
string(REPLACE "-" "_" MUA_ID "${MUA_ID}")
set(MUA_RECOMP_FLAGS -fno-strict-aliasing -g0)

# El código recompilado del juego.
include("${MUA_GEN_DIR}/sources.cmake")
add_library(mua_recomp OBJECT ${GENERATED_SOURCES})
target_include_directories(mua_recomp PRIVATE "${MUA_DIR}" "${MUA_DIR}/src" "${MUA_GEN_DIR}")
target_link_libraries(mua_recomp PRIVATE rex::runtime)
rexglue_apply_target_settings(mua_recomp)
target_precompile_headers(mua_recomp PRIVATE "${MUA_GEN_DIR}/marvel_ultimate_alliance_pch.h")
target_compile_options(mua_recomp PRIVATE ${MUA_RECOMP_FLAGS})

# libmain.so: SDLActivity la carga y llama a su SDL_main.
if(ANDROID)
    add_library(main SHARED ${MUA_HOST_SOURCES} ${MUA_RUNTIME_SOURCES}
        "${CMAKE_CURRENT_SOURCE_DIR}/touch_gamepad_jni.cpp")
    target_link_libraries(main PRIVATE android log)
else()
    add_executable(main ${MUA_HOST_SOURCES} ${MUA_RUNTIME_SOURCES})
    set_target_properties(main PROPERTIES OUTPUT_NAME mua_pc_test)
endif()
target_include_directories(main PRIVATE "${MUA_DIR}" "${MUA_DIR}/src" "${MUA_GEN_DIR}"
    "${REXSDK_DIR}/thirdparty/xxHash")
target_link_libraries(main PRIVATE mua_recomp rex::runtime trg::launcher ${CMAKE_DL_LIBS})
target_compile_definitions(main PRIVATE
    MUA_RUNTIME_${MUA_ID}=1
    MUA_HAS_RECOMPILED_CODE=1
    MUA_RUNTIME_KEY="${MUA_MODULE_KEY}"
    MUA_VERSION_MAJOR=0 MUA_VERSION_MINOR=2 MUA_VERSION_PATCH=0 MUA_VERSION_SUFFIX="-android"
    MUA_TRG_VERSION="${MUA_TRG_VERSION}"
    MUA_BUILD_CONFIG="$<CONFIG>"
    MUA_INPUT_ACTIVITY_CALLBACK=1)
if(TARGET imgui)
    target_include_directories(main PRIVATE $<TARGET_PROPERTY:imgui,INTERFACE_INCLUDE_DIRECTORIES>)
endif()
if(TARGET renderdoc)
    target_include_directories(main PRIVATE $<TARGET_PROPERTY:renderdoc,INTERFACE_INCLUDE_DIRECTORIES>)
endif()
rexglue_configure_target(main GPU_PLUGINS xenos)
