//  SPDX-FileCopyrightText: Copyright 2024-2026 shadPS4 Emulator Project
//  SPDX-License-Identifier: GPL-2.0-or-later

#include "video_core/renderer_vulkan/host_passes/pp_pass.h"

#include "common/assert.h"
#include "core/emulator_settings.h"
#include "video_core/host_shaders/fs_tri_vert.h"
#include "video_core/host_shaders/post_process_frag.h"
#include "video_core/renderer_vulkan/vk_platform.h"
#include "video_core/renderer_vulkan/vk_presenter.h"
#include "video_core/renderer_vulkan/vk_shader_util.h"

#include <boost/container/static_vector.hpp>

#ifdef __ANDROID__
#include "video_core/host_shaders/post_process_fsr1_frag.h"
#include "video_core/host_shaders/post_process_sgsr1_frag.h"
#if defined(GOW3_PORT_LITE) && GOW3_PORT_LITE
#include "video_core/host_shaders/post_process_npu15_frag.h"
#endif
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <span>
#include <utility>
#endif

namespace Vulkan::HostPasses {

void PostProcessingPass::Create(vk::Device device, const vk::Format surface_format) {
    boost::container::static_vector<vk::DescriptorSetLayoutBinding, 2> bindings{
        {
            .binding = 0,
            .descriptorType = vk::DescriptorType::eCombinedImageSampler,
            .descriptorCount = 1,
            .stageFlags = vk::ShaderStageFlagBits::eFragment,
        },
    };

    npu_pipeline.reset();
#if defined(__ANDROID__) && defined(GOW3_PORT_LITE) && GOW3_PORT_LITE
    const char* sr = std::getenv("GOW3_PORT_NPU_SPATIAL");
    const char* direct = std::getenv("GOW3_PORT_SR_FUSED");
    const bool request_npu = sr && !std::strcmp(sr, "1") && (!direct || std::strcmp(direct, "0"));
    if (request_npu) {
        bindings.push_back(vk::DescriptorSetLayoutBinding{
            .binding = 1,
            .descriptorType = vk::DescriptorType::eStorageBuffer,
            .descriptorCount = 1,
            .stageFlags = vk::ShaderStageFlagBits::eFragment,
        });
    }
#endif
    const vk::DescriptorSetLayoutCreateInfo desc_layout_ci{
        .flags = vk::DescriptorSetLayoutCreateFlagBits::ePushDescriptorKHR,
        .bindingCount = static_cast<u32>(bindings.size()),
        .pBindings = bindings.data(),
    };

    desc_set_layout = Check<"create pp descriptor set layout">(
        device.createDescriptorSetLayoutUnique(desc_layout_ci));

    const vk::PushConstantRange push_constants{
        .stageFlags = vk::ShaderStageFlagBits::eFragment,
        .offset = 0,
        .size = sizeof(Settings),
    };

    const auto& vs_module = CompileSPV(FS_TRI_VERT, device);
    ASSERT(vs_module);
    SetObjectName(device, vs_module, "fs_tri.vert");

    const auto& fs_module = CompileSPV(POST_PROCESS_FRAG, device);
    ASSERT(fs_module);
    SetObjectName(device, fs_module, "post_process.frag");

    const std::array shaders_ci{
        vk::PipelineShaderStageCreateInfo{
            .stage = vk::ShaderStageFlagBits::eVertex,
            .module = vs_module,
            .pName = "main",
        },
        vk::PipelineShaderStageCreateInfo{
            .stage = vk::ShaderStageFlagBits::eFragment,
            .module = fs_module,
            .pName = "main",
        },
    };

    const vk::PipelineLayoutCreateInfo layout_info{
        .setLayoutCount = 1U,
        .pSetLayouts = &*desc_set_layout,
        .pushConstantRangeCount = 1,
        .pPushConstantRanges = &push_constants,
    };

    pipeline_layout =
        Check<"create pp pipeline layout">(device.createPipelineLayoutUnique(layout_info));

    const std::array pp_color_formats{
        surface_format,
    };
    const vk::PipelineRenderingCreateInfo pipeline_rendering_ci{
        .colorAttachmentCount = pp_color_formats.size(),
        .pColorAttachmentFormats = pp_color_formats.data(),
    };

    const vk::PipelineVertexInputStateCreateInfo vertex_input_info{
        .vertexBindingDescriptionCount = 0u,
        .vertexAttributeDescriptionCount = 0u,
    };

    const vk::PipelineInputAssemblyStateCreateInfo input_assembly{
        .topology = vk::PrimitiveTopology::eTriangleList,
    };

    const vk::Viewport viewport{
        .x = 0.0f,
        .y = 0.0f,
        .width = 1.0f,
        .height = 1.0f,
        .minDepth = 0.0f,
        .maxDepth = 1.0f,
    };

    const vk::Rect2D scissor = {
        .offset = {0, 0},
        .extent = {1, 1},
    };

    const vk::PipelineViewportStateCreateInfo viewport_info{
        .viewportCount = 1,
        .pViewports = &viewport,
        .scissorCount = 1,
        .pScissors = &scissor,
    };

    const vk::PipelineRasterizationStateCreateInfo raster_state{
        .depthClampEnable = false,
        .rasterizerDiscardEnable = false,
        .polygonMode = vk::PolygonMode::eFill,
        .cullMode = vk::CullModeFlagBits::eBack,
        .frontFace = vk::FrontFace::eClockwise,
        .depthBiasEnable = false,
        .lineWidth = 1.0f,
    };

    const vk::PipelineMultisampleStateCreateInfo multisampling{
        .rasterizationSamples = vk::SampleCountFlagBits::e1,
    };

    const std::array attachments{
        vk::PipelineColorBlendAttachmentState{
            .blendEnable = false,
            .colorWriteMask = vk::ColorComponentFlagBits::eR | vk::ColorComponentFlagBits::eG |
                              vk::ColorComponentFlagBits::eB | vk::ColorComponentFlagBits::eA,
        },
    };

    const vk::PipelineColorBlendStateCreateInfo color_blending{
        .logicOpEnable = false,
        .logicOp = vk::LogicOp::eCopy,
        .attachmentCount = attachments.size(),
        .pAttachments = attachments.data(),
        .blendConstants = std::array{1.0f, 1.0f, 1.0f, 1.0f},
    };

    const std::array dynamic_states{
        vk::DynamicState::eViewport,
        vk::DynamicState::eScissor,
    };

    const vk::PipelineDynamicStateCreateInfo dynamic_info{
        .dynamicStateCount = dynamic_states.size(),
        .pDynamicStates = dynamic_states.data(),
    };

    const vk::GraphicsPipelineCreateInfo pipeline_info{
        .pNext = &pipeline_rendering_ci,
        .stageCount = shaders_ci.size(),
        .pStages = shaders_ci.data(),
        .pVertexInputState = &vertex_input_info,
        .pInputAssemblyState = &input_assembly,
        .pViewportState = &viewport_info,
        .pRasterizationState = &raster_state,
        .pMultisampleState = &multisampling,
        .pColorBlendState = &color_blending,
        .pDynamicState = &dynamic_info,
        .layout = *pipeline_layout,
    };

    pipeline = Check<"create post process pipeline">(device.createGraphicsPipelineUnique(
        /*pipeline_cache*/ {}, pipeline_info));

#ifdef __ANDROID__
#if defined(GOW3_PORT_LITE) && GOW3_PORT_LITE
    if (request_npu) {
        // Failing to build this optional pipeline retains the two-pass SR path.
        const vk::ShaderModuleCreateInfo ci{
            .codeSize = sizeof(POST_PROCESS_NPU15_FRAG),
            .pCode = POST_PROCESS_NPU15_FRAG,
        };
        auto [status, module] = device.createShaderModuleUnique(ci);
        if (status == vk::Result::eSuccess && module) {
            auto stages = shaders_ci;
            stages[1].module = *module;
            auto info = pipeline_info;
            info.pStages = stages.data();
            auto [result, candidate] = device.createGraphicsPipelineUnique({}, info);
            if (result == vk::Result::eSuccess && candidate) npu_pipeline = std::move(candidate);
        }
        std::fprintf(stderr, "PORT_SR decode=%s\n", npu_pipeline ? "fragment" : "compute");
    }
#endif
    // Keep the original pipeline available for native-size frames, HDR and driver fallback.
    // Build just the selected variant, sharing the existing single draw and descriptor.
    spatial_pipeline.reset();
    spatial_name = "off";
    const char* requested = std::getenv("GOW3_PORT_SCALER");
    const char* fallback = std::getenv("GOW3_PORT_LITE_FALLBACK");
    const bool spare = requested && std::strcmp(requested, "fsr41") == 0 &&
                       fallback && std::strcmp(fallback, "sgsr1") == 0;
    std::span<const u32> code;
    if (requested && std::strcmp(requested, "fsr1") == 0) {
        code = POST_PROCESS_FSR1_FRAG;
    } else if (spare || (requested && std::strcmp(requested, "sgsr1") == 0)) {
        // Native-sized Lite output always bypasses this shader via UseSpatial.
        code = POST_PROCESS_SGSR1_FRAG;
    }
    if (!code.empty()) {
        const vk::ShaderModuleCreateInfo shader_info{
            .codeSize = code.size_bytes(),
            .pCode = code.data(),
        };
        auto [status, module] = device.createShaderModuleUnique(shader_info);
        if (status == vk::Result::eSuccess && module) {
            auto stages = shaders_ci;
            stages[1].module = *module;
            auto info = pipeline_info;
            info.pStages = stages.data();
            auto [result, candidate] = device.createGraphicsPipelineUnique({}, info);
            status = result;
            if (result == vk::Result::eSuccess && candidate) {
                spatial_pipeline = std::move(candidate);
                spatial_name = std::strcmp(requested, "fsr1") == 0 ? "fsr1" : "sgsr1";
            }
        }
        if (!spatial_pipeline) {
            std::printf("SPATIAL_SCALER requested=%s fallback=linear vk_result=%d\n",
                        requested, static_cast<int>(status));
        }
    }
#endif

    // Once pipeline is compiled, we don't need the shader module anymore
    device.destroyShaderModule(vs_module);
    device.destroyShaderModule(fs_module);

    // Create sampler resource
    const vk::SamplerCreateInfo sampler_ci{
        .magFilter = vk::Filter::eLinear,
        .minFilter = vk::Filter::eLinear,
        .mipmapMode = vk::SamplerMipmapMode::eNearest,
        .addressModeU = vk::SamplerAddressMode::eClampToEdge,
        .addressModeV = vk::SamplerAddressMode::eClampToEdge,
    };
    sampler = Check<"create pp sampler">(device.createSamplerUnique(sampler_ci));
}

bool PostProcessingPass::UseSpatial(vk::Extent2D input_size, const Frame& frame,
                                    const Settings& settings) const {
    return spatial_pipeline && !settings.hdr && !frame.is_hdr && input_size.width > 0 &&
           input_size.height > 0 && input_size.width < frame.width && input_size.height < frame.height;
}

const char* PostProcessingPass::ActiveScaler(vk::Extent2D input_size, const Frame& frame,
                                             const Settings& settings) const {
    return UseSpatial(input_size, frame, settings) ? spatial_name : "off";
}

void PostProcessingPass::Render(vk::CommandBuffer cmdbuf, vk::ImageView input,
                                vk::Extent2D input_size, Frame& frame, Settings settings, vk::Buffer npu_tensor) {
    if (EmulatorSettings.IsVkHostMarkersEnabled()) {
        cmdbuf.beginDebugUtilsLabelEXT(vk::DebugUtilsLabelEXT{
            .pLabelName = "Host/Post processing",
        });
    }

    constexpr vk::ImageSubresourceRange simple_subresource = {
        .aspectMask = vk::ImageAspectFlagBits::eColor,
        .levelCount = 1,
        .layerCount = 1,
    };
    const std::array<vk::RenderingAttachmentInfo, 1> attachments{{
        {
            .imageView = frame.image_view,
            .imageLayout = vk::ImageLayout::eColorAttachmentOptimal,
            .loadOp = vk::AttachmentLoadOp::eClear,
            .storeOp = vk::AttachmentStoreOp::eStore,
        },
    }};
    const vk::RenderingInfo rendering_info{
        .renderArea{
            .extent{
                .width = frame.width,
                .height = frame.height,
            },
        },
        .layerCount = 1,
        .colorAttachmentCount = attachments.size(),
        .pColorAttachments = attachments.data(),
    };

    vk::DescriptorImageInfo image_info{
        .sampler = *sampler,
        .imageView = input,
        .imageLayout = vk::ImageLayout::eShaderReadOnlyOptimal,
    };

    std::array set_writes{
        vk::WriteDescriptorSet{
            .dstSet = VK_NULL_HANDLE,
            .dstBinding = 0,
            .dstArrayElement = 0,
            .descriptorCount = 1,
            .descriptorType = vk::DescriptorType::eCombinedImageSampler,
            .pImageInfo = &image_info,
        },
    };

    // All descriptors statically used by the selected shader are written on
    // every draw. A tensor belongs to a single validated SDR source frame.
    const bool fused = npu_tensor && npu_pipeline && !settings.hdr && !frame.is_hdr &&
                       frame.width == 1920 && frame.height == 1080;
    vk::DescriptorBufferInfo tensor{.buffer = npu_tensor, .offset = 0, .range = VK_WHOLE_SIZE};
    if (fused) {
        set_writes[0] = vk::WriteDescriptorSet{
            .dstBinding = 1,
            .descriptorCount = 1,
            .descriptorType = vk::DescriptorType::eStorageBuffer,
            .pBufferInfo = &tensor,
        };
    }
    const bool spatial = !fused && UseSpatial(input_size, frame, settings);
    if (spatial) {
        settings.output_width = frame.width;
        settings.output_height = frame.height;
    }
    cmdbuf.bindPipeline(vk::PipelineBindPoint::eGraphics, fused ? *npu_pipeline : spatial ? *spatial_pipeline : *pipeline);

    const std::array viewports = {
        vk::Viewport{
            .width = static_cast<float>(frame.width),
            .height = static_cast<float>(frame.height),
            .minDepth = 0.0f,
            .maxDepth = 1.0f,
        },
    };

    cmdbuf.setViewport(0, viewports);
    cmdbuf.setScissor(0, vk::Rect2D{
                             .extent{
                                 .width = frame.width,
                                 .height = frame.height,
                             },
                         });

    cmdbuf.pushDescriptorSetKHR(vk::PipelineBindPoint::eGraphics, *pipeline_layout, 0, set_writes);
    cmdbuf.pushConstants(*pipeline_layout, vk::ShaderStageFlagBits::eFragment, 0, sizeof(Settings),
                         &settings);

    cmdbuf.beginRendering(rendering_info);
    cmdbuf.draw(3, 1, 0, 0);
    cmdbuf.endRendering();

    const auto post_barrier = vk::ImageMemoryBarrier2{
        .srcStageMask = vk::PipelineStageFlagBits2::eColorAttachmentOutput,
        .srcAccessMask = vk::AccessFlagBits2::eColorAttachmentWrite,
        .dstStageMask = vk::PipelineStageFlagBits2::eFragmentShader,
        .dstAccessMask = vk::AccessFlagBits2::eShaderRead,
        .oldLayout = vk::ImageLayout::eColorAttachmentOptimal,
        .newLayout = vk::ImageLayout::eGeneral,
        .image = frame.image,
        .subresourceRange = simple_subresource,
    };

    cmdbuf.pipelineBarrier2(vk::DependencyInfo{
        .imageMemoryBarrierCount = 1,
        .pImageMemoryBarriers = &post_barrier,
    });

    if (EmulatorSettings.IsVkHostMarkersEnabled()) {
        cmdbuf.endDebugUtilsLabelEXT();
    }
}

} // namespace Vulkan::HostPasses
