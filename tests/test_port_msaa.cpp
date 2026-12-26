// SPDX-License-Identifier: GPL-2.0-or-later
#include "video_core/amdgpu/port_msaa.h"

#include <cassert>
#include <initializer_list>

using namespace AmdGpu::PortMsaa;

struct Layout {
    struct { bool is_depth; } props;
    unsigned num_bits, guest_samples, num_samples = 1;
    unsigned size = 64;
    struct { unsigned levels = 1, layers = 1; } resources{};
};

int main() {
    static_assert(!Requested(true, nullptr) && !Requested(true, ""));
    static_assert(!Requested(false, "1") && !Requested(true, "0"));
    static_assert(!Requested(true, "01") && !Requested(true, "1x"));
    static_assert(Requested(true, "1"));
    assert(!Active());
    for (unsigned count : {1u, 2u, 4u, 8u, 16u}) {
        assert(HostSamples(count) == count);
        single_sample.store(true);
        assert(HostSamples(count) == 1);
        single_sample.store(false);
    }

    const Layout color{{false}, 64, 1};
    Layout depth{{true}, 32, 2};
    assert(PackedDepth(color, depth));
    assert(!PackedDepth(depth, color) && !PackedDepth(depth, depth));
    depth.num_samples = 2;
    assert(!PackedDepth(color, depth));
    depth.num_samples = 1;
    depth.resources.layers = 2;
    assert(!PackedDepth(color, depth));
    depth.resources.layers = 1;
    depth.size = 128;
    assert(!PackedDepth(color, depth));
    depth.size = 64;
    depth.num_bits = 16;
    assert(!PackedDepth(color, depth));
    depth.guest_samples = 4;
    assert(PackedDepth(color, depth));
}
