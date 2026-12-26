// SPDX-License-Identifier: GPL-3.0-or-later
#include "video_core/renderer_vulkan/host_passes/lite_route.h"
#include <cassert>
#include <initializer_list>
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
    using namespace std::chrono_literals;
    // Play through the sequence that used to leave SGSR1 active forever.
    for (int eco_mode = 0; eco_mode <= 1; ++eco_mode) {
        auto now=LiteRoute::Time{} + 10s;
        LiteRoute late;
        late.prefer_spatial = eco_mode != 0;
        for (int i=0; i<1367; ++i) late.Presented(true, now);
        for (int i=0; i<119; ++i) late.Presented(false, now);
        assert(!late.GpuOnly());
        late.Presented(false, now);
        assert(late.cooling && late.GpuOnly() && !late.CanReleaseUnused(false,0));
        assert(!late.reason[0] && !std::strcmp(late.Reason(), "no_timely_htp_results"));
        assert(late.Bypass(now+2999ms) == late.prefer_spatial);
        assert(!late.BeginProbe(now+2999ms));
        late.Presented(true, now+1s);
        assert(late.GpuOnly());
        now += 3s;
        assert(!late.Bypass(now) && late.cooling);
        assert(late.BeginProbe(now) && !late.BeginProbe(now));
        late.ResetHistory(); // warm-up doesn't count as a failed probe
        assert(late.probing && !late.GpuOnly() && late.attempts==0);
        for (int i=0;i<11;++i) late.Presented(i<2, now);
        assert(!late.GpuOnly() && late.probing);
        late.Presented(false, now);
        for (int seconds : {6,12,24,30,30}) {
            assert(late.GpuOnly() && late.retry_at==now+std::chrono::seconds(seconds));
            now=late.retry_at;
            assert(late.BeginProbe(now));
            assert(!late.CanReleaseUnused(false,0));
            for (int i=0;i<12;++i) late.Presented(false,now);
        }
        now=late.retry_at;
        assert(late.BeginProbe(now));
        for (int i=0;i<12;++i) late.Presented(i>=9,now);
        assert(!late.GpuOnly() && !late.probing && late.cooldown_seconds==30);
        for (int i=0;i<60;++i) late.Presented(true,now);
        assert(late.cooldown_seconds==3);
        for (int i=0;i<120;++i) late.Presented(false,now);
        assert(late.BeginProbe(now+3s));
        late.Fallback("inference failed");
        assert(!late.BeginProbe(now+500s) && late.GpuOnly() && !late.probing);
        assert(late.Bypass(now+500s)==late.prefer_spatial);
    }
    assert(!eco.BeginProbe(LiteRoute::Time::max()) && eco.Bypass(LiteRoute::Time::max()));
    std::puts("PASS: HTP timeout retries, warm-up, recovery, bounded backoff and terminal errors");
    std::puts("PASS: Lite handles terminal HTP failure, asynchronous preparation and late results");
}
