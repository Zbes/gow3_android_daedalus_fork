// SPDX-License-Identifier: GPL-2.0-or-later
// Split host sampling from console memory layout, following SpartanPort's
// 10a7864b9c98. Android enables this only for a verified patch and Sync2.
#pragma once

#include <atomic>

namespace AmdGpu::PortMsaa {

// One process runs one game. Publish once during Vulkan initialization,
// before any compiler, preload, or command processing thread is started.
inline std::atomic<bool> single_sample{false};

constexpr bool Requested(bool sync2, const char* value) {
    return sync2 && value && value[0] == '1' && value[1] == '\0';
}

inline bool Active() {
    return single_sample.load(std::memory_order_relaxed);
}

inline unsigned HostSamples(unsigned guest) {
    return guest > 1 && Active() ? 1u : guest;
}

// A single wide float texel can alias several packed guest depth samples.
// Only this direction has a shader path. A byte copy would use different
// texel sizes and write outside the reduced backing.
template <class Info>
constexpr bool PackedDepth(const Info& src, const Info& dst) {
    return !src.props.is_depth && dst.props.is_depth && dst.guest_samples > 1 &&
           src.guest_samples == 1 && src.num_samples == 1 && dst.num_samples == 1 &&
           src.num_bits == dst.num_bits * dst.guest_samples && src.size == dst.size &&
           src.resources.layers == 1 && dst.resources.layers == 1 &&
           src.resources.levels == 1 && dst.resources.levels == 1;
}

} // namespace AmdGpu::PortMsaa
