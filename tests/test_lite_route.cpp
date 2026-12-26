// SPDX-License-Identifier: GPL-3.0-or-later
#include "video_core/renderer_vulkan/host_passes/lite_route.h"
#include <cassert>
using Vulkan::HostPasses::LiteRoute;
int main() {
    LiteRoute y700;
    assert(y700.WaitForGraph("compiling") && y700.WaitForGraph("ready"));
    assert(!y700.GpuOnly());
    assert(!y700.WaitForGraph("qnn_dev_0x36b1"));
    for (int n = 0; n < 300; ++n) y700.Presented(false);
    assert(y700.GpuOnly() && !y700.WaitForGraph("compiling"));
    assert(!std::strcmp(y700.reason,"qnn_dev_0x36b1"));
    LiteRoute fresh;
    for (int n = 0; n < 119; ++n) fresh.Presented(false);
    fresh.Presented(true);
    for (int n = 0; n < 119; ++n) fresh.Presented(false);
    assert(!fresh.GpuOnly());
    fresh.Presented(false);
    assert(fresh.GpuOnly());
    std::puts("PASS: Lite handles terminal HTP failure, asynchronous preparation and late results");
}
