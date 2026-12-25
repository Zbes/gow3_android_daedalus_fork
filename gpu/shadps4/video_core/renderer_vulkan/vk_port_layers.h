// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include <algorithm>
#include <cstdint>

namespace Vulkan::PortLayers {
struct View {
    uint32_t total;
    uint32_t base;
    uint32_t count;
    constexpr uint32_t Available() const {
        return base < total ? std::min(count, total - base) : 0;
    }
};

// Only for 2D <-> 2D. A volume copy uses depth, not a count of array layers.
constexpr uint32_t Shared(View src, View dst) {
    return std::min(src.Available(), dst.Available());
}
} // namespace Vulkan::PortLayers
