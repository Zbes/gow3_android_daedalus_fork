// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include <vulkan/vulkan.h>
#include <cstdint>

namespace Vulkan::ZeroHistory {
inline VkImageMemoryBarrier2 Transition(VkImage image, VkImageLayout from, VkImageLayout to) {
    constexpr auto access = VK_ACCESS_2_MEMORY_READ_BIT | VK_ACCESS_2_MEMORY_WRITE_BIT;
    VkImageMemoryBarrier2 b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER_2};
    b.srcStageMask = b.dstStageMask = VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT;
    b.srcAccessMask = from == VK_IMAGE_LAYOUT_UNDEFINED ? 0 : access;
    b.dstAccessMask = access;
    b.srcQueueFamilyIndex = b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.oldLayout = from;
    b.newLayout = to;
    b.image = image;
    b.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    return b;
}

// The presented frame and our private history image never alias. Group their
// independent barriers on either side of the copy. Keep the same access scopes.
inline void Record(VkCommandBuffer cmd, VkImage frame, VkImage history, bool initialized,
                   std::uint32_t width, std::uint32_t height,
                   PFN_vkCmdPipelineBarrier2 barrier, PFN_vkCmdCopyImage copy) {
    constexpr auto src = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    constexpr auto dst = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    constexpr auto read = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    constexpr auto general = VK_IMAGE_LAYOUT_GENERAL;
    const VkImageMemoryBarrier2 before[]{
        Transition(frame, general, src),
        Transition(history, initialized ? read : VK_IMAGE_LAYOUT_UNDEFINED, dst)
    };
    const VkImageMemoryBarrier2 after[]{
        Transition(history, dst, read), Transition(frame, src, general)
    };
    VkDependencyInfo dep{VK_STRUCTURE_TYPE_DEPENDENCY_INFO};
    dep.imageMemoryBarrierCount = 2;
    dep.pImageMemoryBarriers = before;
    barrier(cmd, &dep);
    VkImageCopy region{};
    region.srcSubresource = region.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    region.extent = {width, height, 1};
    copy(cmd, frame, src, history, dst, 1, &region);
    dep.pImageMemoryBarriers = after;
    barrier(cmd, &dep);
}
} // namespace Vulkan::ZeroHistory
