// SPDX-License-Identifier: GPL-2.0-or-later
#include <cassert>
#include <cstdio>
#include "video_core/renderer_vulkan/port_fg_route.h"
using namespace Vulkan::PortFgRoute;
int main() {
    for (auto filter : {"sgsr1", "fsr1"}) {
        assert(NativeSpatial(true, true, true, filter, 1280, 720, 1920, 1080));
        assert(NativeSpatial(true, true, true, filter, 1600, 900, 1920, 1080));
        assert(NativeSpatial(true, true, true, filter, 960, 540, 1280, 720));
        assert(!NativeSpatial(false, true, true, filter, 1280, 720, 1920, 1080));
        assert(!NativeSpatial(true, false, true, filter, 1280, 720, 1920, 1080));
        assert(!NativeSpatial(true, true, false, filter, 1280, 720, 1920, 1080));
        assert(!NativeSpatial(true, true, true, filter, 1280, 720, 1280, 720));
        assert(!NativeSpatial(true, true, true, filter, 1280, 720, 1920, 1200));
    }
    for (auto filter : {"off", "gsr2", "fsr41"})
        assert(!NativeSpatial(true, true, true, filter, 1280, 720, 1920, 1080));
    for (unsigned i = 0; i < 6; ++i) {
        assert(BeforeScaling(i, false) == (2 <= i && i <= 4));
        assert(!BeforeScaling(i, true));
    }
    puts("PASS: LSFG spatial tiers and fallback routes");
}
