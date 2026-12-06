// Shadow quality: all shadow lights (the game as shipped), only the first one, or none.
//
// The renderer keeps the number of lights that cast shadows at renderer + 38476 (the game caps it at 4):
//   sub_82399AD8  draws the shadow maps: one 512x512 tile per light into a 1024x1024 atlas, then resolves it.
//                 With a count of 0 it returns at once.
//   sub_823980B0  sets the shader constants of each shadow light ("enabled" = 1) from the same count.
// Both read the count in their first instructions with r3 = renderer. This hook lowers it for the call and puts
// it back afterwards, so nothing else in the game sees a different value. With 0 no shadow map is drawn and the
// shaders get no shadow lights: the GPU skips the depth passes, the resolve and the shadow lookups.

#include <algorithm>
#include <cstdint>

#include <rex/cvar.h>
#include <rex/hook.h>
#include <rex/ppc.h>

#include "save_diagnostics.h"

REXCVAR_DEFINE_INT32(mua_shadow_lights, -1, "Marvel Ultimate Alliance",
                     "Lights that cast shadows: -1 = all (original), 1 = only the first, 0 = no shadows");

#if defined(MUA_RUNTIME_MUA1)

namespace {

constexpr uint32_t kShadowLightCountOffset = 38476;

// Runs the guest function with the shadow light count capped by the setting.
template <typename F>
void WithShadowLimit(PPCContext& ctx, uint8_t* base, F call) {
  const int32_t limit = REXCVAR_GET(mua_shadow_lights);
  if (limit < 0) {
    call(ctx, base);
    return;
  }
  const uint32_t address = ctx.r3.u32 + kShadowLightCountOffset;
  const uint32_t original = mua::LoadBE32(base, address);
  const int32_t count = static_cast<int32_t>(original);
  if (count <= limit) {
    call(ctx, base);
    return;
  }
  mua::StoreBE32(base, address, static_cast<uint32_t>(std::max(limit, 0)));
  call(ctx, base);
  mua::StoreBE32(base, address, original);
}

}  // namespace

REX_EXTERN(__imp__sub_82399AD8);
REX_HOOK_RAW(sub_82399AD8) { WithShadowLimit(ctx, base, __imp__sub_82399AD8); }

REX_EXTERN(__imp__sub_823980B0);
REX_HOOK_RAW(sub_823980B0) { WithShadowLimit(ctx, base, __imp__sub_823980B0); }

#endif  // MUA_RUNTIME_MUA1
