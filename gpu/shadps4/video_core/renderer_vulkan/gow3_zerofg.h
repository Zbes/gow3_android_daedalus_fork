// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#if defined(__ANDROID__) && defined(GOW3_PORT_ZEROFG)
#include "common/types.h"
#include "video_core/renderer_vulkan/vk_common.h"
#include <memory>

namespace Vulkan {
class Instance;
class Scheduler;

// Inline ZeroFG uses the present scheduler's own graphics queue. Both history
// images and all generated outputs stay local to the game's VkDevice.
class ZeroFg {
public:
    ZeroFg(const Instance&, u32 factor, bool pacer);
    ~ZeroFg();
    int Process(Scheduler&, vk::Image, u32 width, u32 height, vk::Semaphore ready,
                u64 tick, u32 available, bool reset_history);
    vk::Image Output(u32 index) const;
    void Submitted(u64 tick);
    u64 OffsetNs(u32 index) const;
private:
    struct Batch;
    const Instance& instance;
    u32 factor;
    bool paced;
    std::unique_ptr<Batch> batch;
};
} // namespace Vulkan
#endif
