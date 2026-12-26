// SPDX-License-Identifier: GPL-3.0-or-later
#include "video_core/renderer_vulkan/host_passes/lite_route.h"
#include <cassert>
using Vulkan::HostPasses::LiteRoute;
int main() {
    {
        Vulkan::HostPasses::LiteRoute spatial;
        spatial.prefer_spatial = true;
        for (int i = 0; i < 240; ++i) {
            spatial.Presented(false);
            spatial.ResetHistory();
        }
        assert(!spatial.UseSpatial());
        for (int i = 0; i < 120; ++i) spatial.Presented(false);
        assert(spatial.UseSpatial());
        spatial.ResetHistory();
        assert(spatial.UseSpatial());
    }
    LiteRoute y700;
    assert(y700.WaitForGraph("compiling") && y700.WaitForGraph("ready"));
    assert(!y700.GpuOnly());
    assert(!y700.WaitForGraph("qnn_dev_0x36b1"));
    for (int n = 0; n < 300; ++n) y700.Presented(false);
    assert(y700.GpuOnly() && !y700.WaitForGraph("compiling"));
    assert(!std::strcmp(y700.reason,"qnn_dev_0x36b1"));
    assert(!y700.UseSpatial() && !y700.CanReleaseUnused(false,0));
    LiteRoute eco;
    eco.prefer_spatial = true;
    assert(eco.WaitForGraph("compiling") && !eco.UseSpatial());
    assert(!eco.CanReleaseUnused(false,0));
    assert(!eco.WaitForGraph("qnn_dev_0x36b1") && eco.UseSpatial());
    assert(eco.CanReleaseUnused(false,0));
    assert(!eco.CanReleaseUnused(true,0) && !eco.CanReleaseUnused(false,1));
    LiteRoute fresh;
    fresh.prefer_spatial = true;
    for (int n = 0; n < 119; ++n) fresh.Presented(false);
    fresh.Presented(true);
    for (int n = 0; n < 119; ++n) fresh.Presented(false);
    assert(!fresh.GpuOnly());
    fresh.Presented(false);
    assert(fresh.GpuOnly() && fresh.UseSpatial() && !fresh.CanReleaseUnused(true,240));
    std::puts("PASS: Lite handles terminal HTP failure, asynchronous preparation and late results");
}
