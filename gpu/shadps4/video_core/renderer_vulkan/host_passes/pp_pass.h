//  SPDX-FileCopyrightText: Copyright 2024 shadPS4 Emulator Project
//  SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include "common/types.h"
#include "video_core/renderer_vulkan/vk_common.h"

namespace Vulkan {
class Frame;
}

namespace Vulkan::HostPasses {

class PostProcessingPass {
public:
    struct Settings {
        float gamma = 1.0f;
        u32 hdr = 0;
        u32 srgb_input = 0;
        u32 output_width = 0;
        u32 output_height = 0;
    };

    void Create(vk::Device device, vk::Format surface_format);

    bool HasNpuDecode() const { return static_cast<bool>(npu_pipeline); }

    const char* ActiveScaler(vk::Extent2D input_size, const Frame& frame,
                             const Settings& settings) const;

    void Render(vk::CommandBuffer cmdbuf, vk::ImageView input, vk::Extent2D input_size,
                Frame& output, Settings settings, vk::Buffer npu_tensor = {});

private:
    bool UseSpatial(vk::Extent2D input_size, const Frame& frame, const Settings& settings) const;

    vk::UniquePipeline pipeline{};
    vk::UniquePipeline spatial_pipeline{};
    vk::UniquePipeline npu_pipeline{};
    const char* spatial_name = "off";
    vk::UniquePipelineLayout pipeline_layout{};
    vk::UniqueDescriptorSetLayout desc_set_layout{};
    vk::UniqueSampler sampler{};
};

} // namespace Vulkan::HostPasses
