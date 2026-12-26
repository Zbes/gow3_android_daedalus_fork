// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#if defined(__ANDROID__) && defined(GOW3_PORT_LITE) && GOW3_PORT_LITE
#include <memory>
#include "video_core/renderer_vulkan/vk_common.h"

namespace Vulkan {
class Instance;
class Scheduler;

namespace HostPasses {

class LitePass final {
public:
    struct Result {
        vk::ImageView view{};
        bool used_npu{};
        bool spatial{};
        vk::Buffer tensor{};
    };

    static std::unique_ptr<LitePass> Create(const Instance& instance, vk::Extent2D target,
                                            bool frame_generation, bool fused_decode);
    ~LitePass();

    // Present thread notifications. All command recording is on the draw scheduler.
    void SetFrameGeneration(bool enabled);
    void Invalidate();

    // Draw thread only. Terminal fallback is latched until presenter teardown.
    bool SpatialFallback() const;
    // Publish the reserved HTP job only after the draw queue has the commands.
    void Submitted();

    Result Render(Scheduler& scheduler, vk::CommandBuffer cb, vk::ImageView source,
                  vk::Extent2D input, vk::Extent2D output, bool eligible, bool srgb, bool swap_rb);

private:
    struct State;
    explicit LitePass(std::unique_ptr<State> state);
    std::unique_ptr<State> state;
};

} // namespace HostPasses
} // namespace Vulkan
#endif
