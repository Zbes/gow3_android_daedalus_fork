// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include <string_view>

namespace Vulkan::PortFgRoute {
// Only the verified SDR spatial tiers have a one-to-one frame correspondence.
// Lite owns its temporal slots, GSR2 supplies its own image, and ZeroFG owns
// internal history. None of those paths should bind this scratch image.
constexpr bool NativeSpatial(bool sync2, bool original, bool sdr, std::string_view filter,
                             unsigned w, unsigned h, unsigned out_w, unsigned out_h) {
    if (!sync2 || !original || !sdr || (filter != "fsr1" && filter != "sgsr1")) return false;
    if (out_w == 1280 && out_h == 720)
        return (w == 960 && h == 540) || (w == 854 && h == 480) ||
               (w == 752 && h == 424) || (w == 640 && h == 360) || (w == 426 && h == 240);
    return out_w == 1920 && out_h == 1080 &&
           ((w == 1280 && h == 720) || (w == 1600 && h == 900));
}
constexpr bool BeforeScaling(unsigned factor, bool zero) {
    return !zero && factor >= 2 && factor <= 4;
}
} // namespace Vulkan::PortFgRoute
