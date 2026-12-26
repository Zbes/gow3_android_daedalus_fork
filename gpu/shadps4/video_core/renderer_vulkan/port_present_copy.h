// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include <cstdint>
#include <vulkan/vulkan.h>

namespace Vulkan::PortPresent {
enum class Transfer { ClearAndBlit, Blit, Copy };

// Inspect the fitted rectangle itself. Equal aspect ratios can still round to
// one pixel less than the full destination. Preserve black bars on both paths.
constexpr Transfer Choose(std::uint32_t w, std::uint32_t h, std::uint32_t out_w,
                          std::uint32_t out_h, int x, int y, int right, int bottom,
                          bool exact_rgba8) {
    if (!out_w || !out_h || x != 0 || y != 0 || right != int(out_w) || bottom != int(out_h))
        return Transfer::ClearAndBlit;
    return exact_rgba8 && w == out_w && h == out_h ? Transfer::Copy : Transfer::Blit;
}

// Only real RGBA8 frames going to an equally sized RGBA8 AHB may use this.
// Generated RGB10A2 images must keep the format-converting blit.
inline void Copy(VkCommandBuffer cmd, VkImage src, VkImage dst, std::uint32_t w, std::uint32_t h,
                 PFN_vkCmdCopyImage copy) {
    VkImageCopy region{};
    region.srcSubresource = region.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    region.extent = {w, h, 1};
    copy(cmd, src, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, dst,
         VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);
}
} // namespace Vulkan::PortPresent
