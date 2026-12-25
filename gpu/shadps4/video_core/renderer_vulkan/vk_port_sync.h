// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once

#include <array>
#include <cstdint>
#include <string_view>
#include <vulkan/vulkan.hpp>

namespace Vulkan::PortSync {

inline bool Enabled(const char* requested, uint32_t api, bool feature, bool submit, bool barrier) {
    return requested && std::string_view{requested} == "sync2" && api >= VK_API_VERSION_1_3 &&
           feature && submit && barrier;
}

// One command buffer on one device. Counts are bounded by SubmitInfo::AddWait/AddSignal.
// A frame-ready wait can be in slot zero OR one (the AHB acquire fence is optional).
// The very first consumer can be a transfer, before COLOR_ATTACHMENT_OUTPUT.
template <typename Submission>
inline vk::Result Submit(vk::Queue queue, vk::CommandBuffer buffer, const Submission& info) {
    std::array<vk::SemaphoreSubmitInfo, std::tuple_size_v<decltype(info.wait_semas)>> waits{};
    std::array<vk::SemaphoreSubmitInfo, std::tuple_size_v<decltype(info.signal_semas)>> signals{};
    constexpr auto all = vk::PipelineStageFlagBits2::eAllCommands;
    for (uint32_t i = 0; i < info.num_wait_semas; ++i) {
        waits[i] = vk::SemaphoreSubmitInfo{
            .semaphore = info.wait_semas[i], .value = info.wait_ticks[i], .stageMask = all};
    }
    for (uint32_t i = 0; i < info.num_signal_semas; ++i) {
        signals[i] = vk::SemaphoreSubmitInfo{
            .semaphore = info.signal_semas[i], .value = info.signal_ticks[i], .stageMask = all};
    }
    const vk::CommandBufferSubmitInfo command{.commandBuffer = buffer, .deviceMask = 1};
    const vk::SubmitInfo2 batch{
        .waitSemaphoreInfoCount = info.num_wait_semas,
        .pWaitSemaphoreInfos = waits.data(),
        .commandBufferInfoCount = 1,
        .pCommandBufferInfos = &command,
        .signalSemaphoreInfoCount = info.num_signal_semas,
        .pSignalSemaphoreInfos = signals.data(),
    };
    // Never retry a failed submission with the same timeline values or fence.
    return queue.submit2(batch, info.fence);
}

// Only the presenter uses this bounded translation. Preserve queue ownership,
// full subresource ranges, layouts and dependencies, including external LSFG images.
inline void Barrier(bool enabled, vk::CommandBuffer cmd, vk::PipelineStageFlags src,
                    vk::PipelineStageFlags dst, vk::DependencyFlags flags,
                    vk::ArrayProxy<const vk::MemoryBarrier> memory,
                    vk::ArrayProxy<const vk::BufferMemoryBarrier> buffers,
                    vk::ArrayProxy<const vk::ImageMemoryBarrier> images) {
    std::array<vk::ImageMemoryBarrier2, 2> converted{};
    if (!enabled || !buffers.empty() || memory.size() > 1 || images.size() > converted.size()) {
        cmd.pipelineBarrier(src, dst, flags, memory, buffers, images);
        return;
    }
    const vk::PipelineStageFlags2 from{static_cast<VkPipelineStageFlags>(src)};
    // All presenter releases to BOTTOM_OF_PIPE have an empty destination access mask.
    const vk::PipelineStageFlags2 to{dst == vk::PipelineStageFlagBits::eBottomOfPipe
                                           ? 0u : static_cast<VkPipelineStageFlags>(dst)};
    vk::MemoryBarrier2 global{};
    if (!memory.empty()) {
        const auto& m = memory.front();
        global = vk::MemoryBarrier2{
            .pNext = m.pNext,
            .srcStageMask = from,
            .srcAccessMask = vk::AccessFlags2{static_cast<VkAccessFlags>(m.srcAccessMask)},
            .dstStageMask = to,
            .dstAccessMask = vk::AccessFlags2{static_cast<VkAccessFlags>(m.dstAccessMask)},
        };
    }
    uint32_t i = 0;
    for (const auto& b : images) {
        converted[i++] = vk::ImageMemoryBarrier2{
            .pNext = b.pNext,
            .srcStageMask = from,
            .srcAccessMask = vk::AccessFlags2{static_cast<VkAccessFlags>(b.srcAccessMask)},
            .dstStageMask = to,
            .dstAccessMask = vk::AccessFlags2{static_cast<VkAccessFlags>(b.dstAccessMask)},
            .oldLayout = b.oldLayout, .newLayout = b.newLayout,
            .srcQueueFamilyIndex = b.srcQueueFamilyIndex, .dstQueueFamilyIndex = b.dstQueueFamilyIndex,
            .image = b.image, .subresourceRange = b.subresourceRange,
        };
    }
    cmd.pipelineBarrier2(vk::DependencyInfo{
        .dependencyFlags = flags,
        .memoryBarrierCount = memory.size(), .pMemoryBarriers = &global,
        .imageMemoryBarrierCount = images.size(), .pImageMemoryBarriers = converted.data(),
    });
}
} // namespace Vulkan::PortSync
