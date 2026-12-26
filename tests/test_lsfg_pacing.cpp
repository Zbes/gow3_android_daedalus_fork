// SPDX-License-Identifier: GPL-2.0-or-later
#include <cassert>
#include <chrono>
#include <cstdio>
#include <initializer_list>
#include "video_core/renderer_vulkan/lsfg_pair_pacing.h"

int main() {
    using namespace std::chrono_literals;
    using Gate = Vulkan::LsfgPairPacing;
    Gate gate;
    auto t = Gate::Time{} + 2s;
    for (auto mult : {0u, 1u, 3u, 4u}) {
        gate.Configure(mult, true);
        gate.Display(120);
        assert(!gate.PollDue(t) && !gate.Ordered(t));
    }
    gate.Configure(2, false);
    gate.Display(120);
    assert(!gate.Ordered(t));
    gate.Configure(2, true);
    assert(gate.PollDue(t) && !gate.Ordered(t));
    assert(!gate.PollDue(t + 249ms) && gate.PollDue(t + 250ms));
    for (auto hz : {0u, 60u, 90u, 119u, 9999u}) {
        gate.Display(hz);
        assert(!gate.Ordered(t));
    }
    for (auto hz : {120u, 144u, 165u, 240u}) {
        gate.Display(hz);
        for (int i = 0; i < 120; ++i) {
            assert(gate.Ordered(t));
            assert(!gate.BackOff(t, t + 8333us));
            t += 8333us;
        }
    }
    assert(!gate.BackOff(t, t + 17ms)); // isolated late callback
    t += 17ms;
    assert(!gate.BackOff(t, t + 1ms));
    t += 1ms;
    for (int n = 0; n < 3; ++n) {
        assert(gate.BackOff(t, t + 16667us) == (n == 2));
        t += 16667us;
    }
    assert(!gate.Ordered(t + 4999ms));
    gate.Display(120);
    assert(!gate.Ordered(t + 4999ms));
    t += 5s;
    assert(gate.Ordered(t));
    assert(gate.BackOff(t, t + 50ms));
    t += 50ms;
    assert(!gate.Ordered(t));
    gate.Display(60);
    assert(!gate.Ordered(t + 5s));
    gate.Configure(2, true);
    assert(!gate.Ordered(t)); // no stale high-rate hint on change
    std::puts("PASS: LSFG x2 ordered pairs, live refresh, stalls, cooldown and reset");
}
