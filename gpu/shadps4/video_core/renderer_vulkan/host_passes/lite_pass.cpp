// SPDX-License-Identifier: GPL-3.0-or-later
// Android presenter integration for the Asterwake FSR 4.1.2 Lite colour-only path.
#if defined(__ANDROID__) && defined(GOW3_PORT_LITE) && GOW3_PORT_LITE

#if !defined(__aarch64__) || !defined(__ANDROID_API__) || __ANDROID_API__ < 30
#error Lite requires Android ARM64 API 30 or later
#endif
#include "video_core/renderer_vulkan/host_passes/lite_pass.h"
#include "video_core/renderer_vulkan/host_passes/lite_route.h"
#include "video_core/renderer_vulkan/vk_instance.h"
#include "video_core/renderer_vulkan/vk_scheduler.h"
#include <vk_mem_alloc.h>
#include "fsr412_lite.h"
#include "vka_ndsr_fsr4in.h"
#include "port_sr_shader.h"
#include "port_sr_pack.h"

#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <pthread.h>
#include <string>
#include <unistd.h>
#include <utility>

namespace {
// Only the recording thread enters the three C callbacks. The HTP worker never owns
// the draw scheduler. Its completion does not retire descriptor sets or colour images.
thread_local Vulkan::Scheduler* recording = nullptr;
}

extern "C" uint64_t vka_rp_fence() {
    return recording->CurrentTick();
}
extern "C" uint64_t vka_done() {
    auto* timeline = recording->GetWorkSemaphore();
    timeline->Refresh();
    return timeline->KnownGpuTick();
}
extern "C" void vka_after(uint64_t fence, void (*fn)(void*), void* arg) {
    // The adapter only retires replaced copies on the tick being recorded.
    if (!fn || !recording || fence > recording->CurrentTick()) {
        std::fprintf(stderr, "PORT_LITE error 0 0 0 0 invalid_retirement\n");
        return;
    }
    recording->DeferOperation([fn, arg] { fn(arg); });
}

namespace Vulkan::HostPasses {
namespace {
constexpr VkFormat fp16 = VK_FORMAT_R16G16B16A16_SFLOAT;
constexpr auto read_only = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
constexpr auto general = VK_IMAGE_LAYOUT_GENERAL;
constexpr VkImageSubresourceRange colour{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
constexpr VkImageUsageFlags output_usage = VK_IMAGE_USAGE_STORAGE_BIT |
    VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
using Clock = std::chrono::steady_clock;

bool FillDispatch(const Instance& instance, WlVkDispatch& d) {
    // Use the loader selected by this VkInstance, including custom Turnip.
    if (!instance.SupportsPortLite()) return false;
    d.instance = instance.GetInstance();
    d.phys_dev = instance.GetPhysicalDevice();
    d.device = instance.GetDevice();
    d.graphics_qf = instance.GetGraphicsQueueFamilyIndex();
    const auto get = VULKAN_HPP_DEFAULT_DISPATCHER.vkGetInstanceProcAddr;
    d.GetDeviceProcAddr = VULKAN_HPP_DEFAULT_DISPATCHER.vkGetDeviceProcAddr;
    if (!get || !d.GetDeviceProcAddr) return false;
#define GET_I(name) do { \
    d.name = reinterpret_cast<PFN_vk##name>(get(d.instance, "vk" #name)); \
    if (!d.name) return false; \
} while (0)
    GET_I(GetPhysicalDeviceProperties);
    GET_I(GetPhysicalDeviceProperties2);
    GET_I(GetPhysicalDeviceMemoryProperties);
    GET_I(GetPhysicalDeviceFormatProperties);
    GET_I(GetPhysicalDeviceQueueFamilyProperties);
#undef GET_I
#define GET_D(name) do { \
    d.name = reinterpret_cast<PFN_vk##name>(d.GetDeviceProcAddr(d.device, "vk" #name)); \
    if (!d.name) return false; \
} while (0)
    GET_D(CreateBuffer);
    GET_D(DestroyBuffer);
    GET_D(GetBufferMemoryRequirements);
    GET_D(BindBufferMemory);
    GET_D(AllocateMemory);
    GET_D(FreeMemory);
    GET_D(MapMemory);
    GET_D(UnmapMemory);
    GET_D(CreateImage);
    GET_D(DestroyImage);
    GET_D(GetImageMemoryRequirements);
    GET_D(BindImageMemory);
    GET_D(CreateImageView);
    GET_D(DestroyImageView);
    GET_D(CreateSampler);
    GET_D(DestroySampler);
    GET_D(CreateShaderModule);
    GET_D(DestroyShaderModule);
    GET_D(CreateDescriptorSetLayout);
    GET_D(DestroyDescriptorSetLayout);
    GET_D(CreateDescriptorPool);
    GET_D(DestroyDescriptorPool);
    GET_D(AllocateDescriptorSets);
    GET_D(UpdateDescriptorSets);
    GET_D(CmdBindDescriptorSets);
    GET_D(CreatePipelineLayout);
    GET_D(DestroyPipelineLayout);
    GET_D(CreateComputePipelines);
    GET_D(DestroyPipeline);
    GET_D(CmdBindPipeline);
    GET_D(CmdPushConstants);
    GET_D(CmdDispatch);
    GET_D(CmdPipelineBarrier);
    GET_D(CmdClearColorImage);
    GET_D(CmdFillBuffer);
    GET_D(CmdCopyBuffer);
    GET_D(CmdBlitImage);
    GET_D(CmdCopyImage);
    GET_D(CreateEvent);
    GET_D(DestroyEvent);
    GET_D(ResetEvent);
    GET_D(GetEventStatus);
    GET_D(CmdSetEvent);
    GET_D(CreateQueryPool);
    GET_D(DestroyQueryPool);
    GET_D(CmdResetQueryPool);
    GET_D(CmdWriteTimestamp);
    GET_D(GetQueryPoolResults);
    GET_D(GetAndroidHardwareBufferPropertiesANDROID);
#undef GET_D
    // The checked Lite permutation uses compute subgroup quad operations.
    d.has_compute_derivs = d.has_f16 = d.has_int_dot = 1;
    d.has_ext_ahb = d.has_qf_foreign = 1; // required by this Android swapchain
    VkPhysicalDeviceProperties props{};
    d.GetPhysicalDeviceProperties(d.phys_dev, &props);
    d.has_timestamps = props.limits.timestampComputeAndGraphics;
    d.timestamp_period = props.limits.timestampPeriod;
    // Keep the natural Adreno wave size.
    return VULKAN_HPP_DEFAULT_DISPATCHER.vkCmdPushDescriptorSetKHR != nullptr;
}

struct Image {
    VkImage image{};
    VmaAllocation memory{};
    VkImageView view{};
    VkFormat format{};
    vk::Extent2D size{};

    bool View(const WlVkDispatch& d, VkImageView& out, bool opaque) const {
        VkImageViewCreateInfo ci{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        ci.image = image;
        ci.viewType = VK_IMAGE_VIEW_TYPE_2D;
        ci.format = format;
        ci.subresourceRange = colour;
        if (opaque) ci.components.a = VK_COMPONENT_SWIZZLE_ONE;
        return d.CreateImageView(d.device, &ci, nullptr, &out) == VK_SUCCESS;
    }
    bool Create(const WlVkDispatch& d, VmaAllocator allocator, vk::Extent2D extent,
                VkFormat fmt, VkImageUsageFlags usage) {
        size = extent;
        format = fmt;
        VkImageCreateInfo ci{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        ci.imageType = VK_IMAGE_TYPE_2D;
        ci.format = format;
        ci.extent = {size.width, size.height, 1};
        ci.mipLevels = ci.arrayLayers = 1;
        ci.samples = VK_SAMPLE_COUNT_1_BIT;
        ci.tiling = VK_IMAGE_TILING_OPTIMAL;
        ci.usage = usage;
        VmaAllocationCreateInfo alloc{};
        alloc.usage = VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE;
        if (vmaCreateImage(allocator, &ci, &alloc, &image, &memory, nullptr) != VK_SUCCESS) {
            image = VK_NULL_HANDLE;
            return false;
        }
        return View(d, view, false);
    }
    void Destroy(const WlVkDispatch& d, VmaAllocator allocator) {
        if (view) d.DestroyImageView(d.device, view, nullptr);
        if (image) vmaDestroyImage(allocator, image, memory);
    }
    WlFsr4ImageRef Ref(VkImageLayout layout) const {
        WlFsr4ImageRef r{};
        r.vk_image = (uint64_t)(uintptr_t)image;
        r.vk_view = (uint64_t)(uintptr_t)view;
        r.vk_format = format;
        r.vk_layout = layout;
        r.width = size.width;
        r.height = size.height;
        r.aspect = VK_IMAGE_ASPECT_COLOR_BIT;
        return r;
    }
};

bool Exact(const char* key, const char* expected) {
    const char* p = std::getenv(key);
    return p && std::strcmp(p, expected) == 0;
}

} // namespace

struct LitePass::State {
    enum Phase { Idle, Loading, Ready, Failed };
    std::atomic<Phase> phase{Idle};
    std::atomic<bool> suspended{false}, discontinuity{true};
    WlVkDispatch d{};
    VmaAllocator allocator{};
    std::string directory;
    vk::Extent2D input{}, output{};
    WlFsr412Lite* ctx{};
    Image linear, depth, motion, result;
    VkImageView opaque_result{};
    VkSampler nearest{};
    VkDescriptorSetLayout descriptors{};
    VkPipelineLayout layout{};
    VkPipeline convert{};
    pthread_t worker{}, cleanup{};
    bool cleanup_started{};
    bool started{}, initialized{}, last_srgb{}, last_swap{};
    Clock::time_point last_frame{}, last_log{};
    uint64_t seq{}, dispatched{}, consumed{};
    uint32_t gpu_us{}, htp_us{};
    LiteRoute route;
    bool spatial{}, fused{}, pending_job{};
    const char* last_status = "";
    const char* failure = "initialization";
    char init_error[112]{};
    bool released{};

    ~State() {
        // Presenter already drained the draw timeline and reset the command buffer.
        if (started) pthread_join(worker, nullptr);
        if (cleanup_started) pthread_join(cleanup, nullptr);
        ReleaseResources();
    }
    void ReleaseResources() {
        if (released) return;
        released = true;
        if (ctx) wl_fsr412_lite_destroy(ctx);
        ctx = nullptr;
        if (convert) d.DestroyPipeline(d.device, convert, nullptr);
        if (layout) d.DestroyPipelineLayout(d.device, layout, nullptr);
        if (descriptors) d.DestroyDescriptorSetLayout(d.device, descriptors, nullptr);
        if (nearest) d.DestroySampler(d.device, nearest, nullptr);
        if (opaque_result) d.DestroyImageView(d.device, opaque_result, nullptr);
        for (auto* image : {&linear, &depth, &motion, &result}) image->Destroy(d, allocator);
    }

    void FailPreparation(const char* reason) {
        // Only before we record conversion or submit any Lite work. Copy diagnostics
        // before freeing the C context that owns the graph/compiler error string.
        std::snprintf(init_error, sizeof(init_error), "%s", reason ? reason : "preparation");
        failure = init_error;
        ReleaseResources();
        phase.store(Failed, std::memory_order_release);
    }

    // No NPU claim without a completed previous-frame job. Bound diagnostic traffic
    // if the GPU alternates with HTP during thermal or scheduling changes.
    void Report(const char* status, const char* reason = "") {
        const auto now = Clock::now();
        const bool changed = std::strcmp(last_status, status) != 0;
        const bool switched = (*last_status == 'n' && *status == 'g') ||
                              (*last_status == 'g' && *status == 'n');
        if ((!changed && now - last_log < std::chrono::seconds(2)) ||
            (switched && !(*status == 'n' && consumed == 1) && now - last_log < std::chrono::milliseconds(500))) return;
        last_log = now;
        last_status = status;
        char stats[272]{};
        if (!spatial && dispatched && ctx) wl_fsr412_lite_stats(ctx, stats, sizeof(stats));
        std::fprintf(stderr, "PORT_LITE %s %u %u %llu %llu %s %s\n", status,
                     (*status == 'n' || *status == 's') ? htp_us : 0, gpu_us,
                     static_cast<unsigned long long>(consumed),
                     static_cast<unsigned long long>(dispatched), reason ? reason : "", stats);
    }

    bool Prepare() {
        failure = "input_pipeline";
        VkSamplerCreateInfo sampler_info{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
        sampler_info.addressModeU = sampler_info.addressModeV = sampler_info.addressModeW =
            VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        if (d.CreateSampler(d.device, &sampler_info, nullptr, &nearest) != VK_SUCCESS) return false;
        const VkDescriptorSetLayoutBinding binding[] = {
            {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr},
            {1, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr},
            {2, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr},
        };
        VkDescriptorSetLayoutCreateInfo ds{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        ds.flags = VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR;
        ds.bindingCount = spatial ? 3 : 2;
        ds.pBindings = binding;
        if (d.CreateDescriptorSetLayout(d.device, &ds, nullptr, &descriptors) != VK_SUCCESS)
            return false;
        const VkPushConstantRange push{VK_SHADER_STAGE_COMPUTE_BIT, 0, 3 * sizeof(uint32_t)};
        VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        pl.setLayoutCount = pl.pushConstantRangeCount = 1;
        pl.pSetLayouts = &descriptors;
        pl.pPushConstantRanges = &push;
        if (d.CreatePipelineLayout(d.device, &pl, nullptr, &layout) != VK_SUCCESS) return false;
        VkShaderModuleCreateInfo shader{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        shader.codeSize = fused ? sizeof(port_sr_pack) :
                          spatial ? sizeof(port_sr_shader) : sizeof(vka_ndsr_fsr4in);
        shader.pCode = fused ? port_sr_pack : spatial ? port_sr_shader : vka_ndsr_fsr4in;
        VkShaderModule module{};
        if (d.CreateShaderModule(d.device, &shader, nullptr, &module) != VK_SUCCESS) return false;
        VkComputePipelineCreateInfo ci{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        ci.layout = layout;
        ci.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        ci.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
        ci.stage.module = module;
        ci.stage.pName = "main";
        const auto rc = d.CreateComputePipelines(d.device, VK_NULL_HANDLE, 1, &ci, nullptr, &convert);
        d.DestroyShaderModule(d.device, module, nullptr);
        if (rc != VK_SUCCESS || !convert) return false;

        failure = "working_images";
        if (spatial) {
            if (!fused && (!result.Create(d, allocator, output, fp16, output_usage) ||
                           !result.View(d, opaque_result, true))) return false;
            ctx = port_sr_create(&d, directory.c_str());
            if (!ctx || !wl_fsr412_lite_is_gpu_ready(ctx)) {
                failure = ctx ? wl_fsr412_lite_fail_reason(ctx) : "sr_create";
                return false;
            }
            return true;
        }
        const auto blank = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        if (!linear.Create(d, allocator, input, fp16, VK_IMAGE_USAGE_STORAGE_BIT |
                           VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_SAMPLED_BIT) ||
            !depth.Create(d, allocator, input, VK_FORMAT_R32_SFLOAT, blank) ||
            !motion.Create(d, allocator, input, VK_FORMAT_R16G16_SFLOAT, blank) ||
            !result.Create(d, allocator, output, fp16, output_usage) ||
            !result.View(d, opaque_result, true)) return false;

        ctx = wl_fsr412_lite_create(&d, directory.c_str(), "balanced", output.height == 720, 1);
        if (!ctx || !wl_fsr412_lite_is_gpu_ready(ctx)) {
            failure = ctx ? wl_fsr412_lite_fail_reason(ctx) : "lite_create";
            return false;
        }
        return true;
    }

    void Start() {
        phase.store(Loading);
        started = pthread_create(&worker, nullptr, [](void* arg) -> void* {
            auto& self = *static_cast<State*>(arg);
            if (self.Prepare()) self.phase.store(Ready, std::memory_order_release);
            else self.FailPreparation(self.failure);
            return nullptr;
        }, this) == 0;
        if (!started) {
            failure = "init_thread";
            phase.store(Failed);
        }
    }

    void Transition(VkCommandBuffer cb, const Image& image, VkImageLayout before,
                    VkImageLayout after, VkAccessFlags access) {
        VkImageMemoryBarrier bar{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        bar.srcAccessMask = before == VK_IMAGE_LAYOUT_UNDEFINED ? 0 : VK_ACCESS_TRANSFER_WRITE_BIT;
        bar.dstAccessMask = access;
        bar.oldLayout = before;
        bar.newLayout = after;
        bar.srcQueueFamilyIndex = bar.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        bar.image = image.image;
        bar.subresourceRange = colour;
        d.CmdPipelineBarrier(cb, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
                             0, 0, nullptr, 0, nullptr, 1, &bar);
    }

    void Convert(VkCommandBuffer cb, VkImageView source, bool srgb) {
        // All working images are private to this queue. The result was sampled by the
        // previous PP draw. Its layout is also the Lite API's declared exit layout.
        if (!initialized) {
            Transition(cb, linear, VK_IMAGE_LAYOUT_UNDEFINED, general, VK_ACCESS_SHADER_WRITE_BIT);
            Transition(cb, result, VK_IMAGE_LAYOUT_UNDEFINED, read_only, VK_ACCESS_SHADER_READ_BIT);
            for (auto* image : {&depth, &motion}) {
                constexpr auto dst = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
                Transition(cb, *image, VK_IMAGE_LAYOUT_UNDEFINED, dst, VK_ACCESS_TRANSFER_WRITE_BIT);
                VkClearColorValue clear{};
                if (image == &depth) clear.float32[0] = 0.5f;
                d.CmdClearColorImage(cb, image->image, dst, &clear, 1, &colour);
                Transition(cb, *image, dst, read_only, VK_ACCESS_SHADER_READ_BIT);
            }
            initialized = true;
        }
        VkMemoryBarrier memory{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
        memory.srcAccessMask = VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT;
        memory.dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT |
                               VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT;
        d.CmdPipelineBarrier(cb, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
                             VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                             0, 1, &memory, 0, nullptr, 0, nullptr);
        const VkDescriptorImageInfo images[] = {
            {nearest, source, read_only}, {VK_NULL_HANDLE, linear.view, general}};
        VkWriteDescriptorSet writes[2]{};
        for (uint32_t i = 0; i < 2; ++i) {
            writes[i].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            writes[i].dstBinding = i;
            writes[i].descriptorCount = 1;
            writes[i].descriptorType = i ? VK_DESCRIPTOR_TYPE_STORAGE_IMAGE
                                         : VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            writes[i].pImageInfo = &images[i];
        }
        d.CmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_COMPUTE, convert);
        VULKAN_HPP_DEFAULT_DISPATCHER.vkCmdPushDescriptorSetKHR(
            cb, VK_PIPELINE_BIND_POINT_COMPUTE, layout, 0, 2, writes);
        // The Vulkan SRGB view already decodes 8-bit input. Only the 10-bit SRGB
        // buffer, sampled as UNORM, needs the explicit transfer function.
        const uint32_t pc[] = {input.width, input.height, srgb ? 2u : 0u};
        d.CmdPushConstants(cb, layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(pc), pc);
        d.CmdDispatch(cb, (input.width + 7) / 8, (input.height + 7) / 8, 1);
    }

    Result Spatial(Scheduler& scheduler, VkCommandBuffer cb, VkImageView source, bool srgb,
                   bool reset) {
        VkBuffer input_buf{}, previous{};
        const int ready = port_sr_begin(ctx, cb, reset, &input_buf);
        if (ready <= 0) {
            if (ready < 0) route.Fallback("sr_inference_failed");
            else route.Presented(false);
            Report("off", route.GpuOnly() ? route.Reason() : "sr_busy");
            return {};
        }
        // The new input and the preceding result have separate storage. Order
        // the pack after any earlier fragment reads of this reused slot.
        VkImageMemoryBarrier image{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        image.srcAccessMask = initialized ? VK_ACCESS_SHADER_READ_BIT : 0;
        image.dstAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
        image.srcQueueFamilyIndex = image.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        image.image = result.image;
        image.oldLayout = initialized ? read_only : VK_IMAGE_LAYOUT_UNDEFINED;
        image.newLayout = general;
        image.subresourceRange = colour;
        if (fused) {
            // Only reuse of this slot needs ordering. QNN FOREIGN ownership
            // and the input image transition are handled independently.
            VkBufferMemoryBarrier slot{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};
            slot.srcAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT |
                                 VK_ACCESS_HOST_READ_BIT | VK_ACCESS_HOST_WRITE_BIT;
            slot.dstAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
            slot.srcQueueFamilyIndex = slot.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            slot.buffer = input_buf;
            slot.size = VK_WHOLE_SIZE;
            d.CmdPipelineBarrier(cb, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT |
                VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_HOST_BIT,
                VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, nullptr, 1, &slot, 0, nullptr);
        } else {
            VkMemoryBarrier slots{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
            slots.srcAccessMask = VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT | VK_ACCESS_HOST_WRITE_BIT;
            slots.dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT;
            d.CmdPipelineBarrier(cb, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT | VK_PIPELINE_STAGE_HOST_BIT,
                                 VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 1, &slots, 0, nullptr, 1, &image);
        }
        initialized = true;
        const VkDescriptorImageInfo images[] = {
            {nearest, source, read_only}, {VK_NULL_HANDLE, result.view, general}};
        VkWriteDescriptorSet writes[3]{};
        for (uint32_t i = 0; i < 3; ++i) {
            writes[i].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            writes[i].dstBinding = i;
            writes[i].descriptorCount = 1;
            writes[i].descriptorType = i == 2 ? VK_DESCRIPTOR_TYPE_STORAGE_BUFFER :
                i ? VK_DESCRIPTOR_TYPE_STORAGE_IMAGE : VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            if (i < 2) writes[i].pImageInfo = &images[i];
        }
        d.CmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_COMPUTE, convert);
        const auto run = [&](VkBuffer buffer, bool unpack) {
            const VkDescriptorBufferInfo info{buffer, 0, VK_WHOLE_SIZE};
            writes[2].pBufferInfo = &info;
            // Pack-only SPIR-V has bindings 0 and 2. Never bind a null
            // storage image or allocate a full-size dummy for binding 1.
            if (fused) writes[1] = writes[2];
            VULKAN_HPP_DEFAULT_DISPATCHER.vkCmdPushDescriptorSetKHR(
                cb, VK_PIPELINE_BIND_POINT_COMPUTE, layout, 0, fused ? 2 : 3, writes);
            const uint32_t pc[] = {unpack ? 1u : 0u, srgb ? 1u : 0u, 640u * 360u * 9u};
            d.CmdPushConstants(cb, layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(pc), pc);
            d.CmdDispatch(cb, unpack ? 240 : 160, unpack ? 135 : 90, 1);
        };
        run(input_buf, false);
        const int pair = port_sr_record(ctx, cb, &previous, &htp_us);
        ++dispatched;
        pending_job = true;
        if (!fused) {
            if (previous) run(previous, true);
            image.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
            image.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
            image.oldLayout = general;
            image.newLayout = read_only;
            d.CmdPipelineBarrier(cb, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                                 VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, 0, nullptr, 0, nullptr, 1, &image);
        }
        scheduler.InvalidateGraphicsBindings();
        if (discontinuity.load() || suspended.load()) {
            discontinuity.store(true);
            return {};
        }
        if (pair < 0) route.Fallback("sr_inference_failed");
        else if (pair == 2) route.ResetHistory();
        else route.Presented(previous != VK_NULL_HANDLE);
        if (!previous) {
            // PORT_VIDEO already reports the actual fallback on a single miss.
            // Keep setup/errors and cooldown; PORT_SR_TIMING counts every miss.
            if (pair != 0 || route.GpuOnly())
                Report("off", route.GpuOnly() ? route.Reason() : "sr_priming");
            return {};
        }
        ++consumed;
        Report("spatial", "polyphase_3_2");
        if (fused) return {vk::ImageView{}, true, true, vk::Buffer{previous}};
        return {vk::ImageView{opaque_result}, true, true};
    }

    Result Dispatch(Scheduler& scheduler, VkCommandBuffer cb, VkImageView source,
                    bool srgb, bool swap_rb) {
        const auto now = Clock::now();
        const bool reset = discontinuity.exchange(false) || srgb != last_srgb ||
                           swap_rb != last_swap || now - last_frame > std::chrono::milliseconds(150);
        last_srgb = srgb;
        last_swap = swap_rb;
        last_frame = now;
        if (spatial) return Spatial(scheduler, cb, source, srgb, reset);
        if (reset) wl_fsr412_lite_reset(ctx);
        WlFsr4FrameDesc frame{};
        frame.seq = seq;
        frame.render_w = input.width;
        frame.render_h = input.height;
        frame.output_w = output.width;
        frame.output_h = output.height;
        frame.pre_exposure = frame.mv_scale_x = frame.mv_scale_y = 1.0f;
        // Only colour is available at presentation. No inferred game jitter or motion.
        frame.flags = WLFSR4_FLAG_COLOR_ONLY | (reset ? WLFSR4_FLAG_RESET : 0u);
        frame.color = linear.Ref(general);
        frame.depth = depth.Ref(read_only);
        frame.motion = motion.Ref(read_only);
        frame.output = result.Ref(read_only);
        Convert(cb, source, srgb);
        int used = 0;
        const char* why = nullptr;
        recording = &scheduler;
        const int mode = route.GpuOnly() ? 0 : (route.prefer_spatial ? PORT_LITE_PREFER_SPATIAL : 1);
        const int rc = wl_fsr412_lite_dispatch(
            ctx, cb, &frame, linear.image, fp16, input.width, input.height,
            depth.image, depth.format, motion.image, motion.format, VK_NULL_HANDLE,
            VK_FORMAT_UNDEFINED, result.image, fp16, output_usage, output.width, output.height,
            mode, 0.0f, &used, &gpu_us, &htp_us, &dispatched, &why);
        recording = nullptr;
        scheduler.InvalidateGraphicsBindings();
        // The first Vulkan/HTP binding can fail inside dispatch. Upstream
        // then runs its INT8 GPU passes in the same command buffer.
        if (!route.GpuOnly() && !wl_fsr412_lite_is_npu_ready(ctx))
            route.Fallback(wl_fsr412_lite_npu_state(ctx));
        // rc=1 preserves the newly queued input. Resetting the history here
        // would invalidate every subsequent pair, including the retry probe.
        if ((rc != 2 && rc != 1) || discontinuity.load() || suspended.load()) {
            discontinuity.store(true);
            Report("off", why);
            return {};
        }
        const bool was_probing = route.probing;
        if (used) ++consumed;
        if (reset && !used) route.ResetHistory();
        else route.Presented(used != 0, now);
        if (mode) port_lite_timing(ctx, route.GpuOnly() || (was_probing && !route.probing));
        if (rc == 1) {
            if (reset || route.GpuOnly()) Report("off", route.GpuOnly() ? route.Reason() : why);
            return {};
        }
        Report(used ? "npu" : "gpu", route.GpuOnly() ? route.Reason() : why);
        return {vk::ImageView{opaque_result}, used != 0};
    }
};

LitePass::LitePass(std::unique_ptr<State> value) : state{std::move(value)} {}
LitePass::~LitePass() = default;

std::unique_ptr<LitePass> LitePass::Create(const Instance& instance, vk::Extent2D target,
                                            bool frame_generation, bool fused_decode) {
    if (!Exact("GOW3_PORT_SCALER", "fsr41")) return nullptr;
    const char* path = std::getenv("GOW3_PORT_LITE_DIR");
    if (frame_generation || !instance.UsesPortSync2() || !path || path[0] != '/' ||
        std::strlen(path) >= 512 || access(path, R_OK | W_OK | X_OK) != 0) {
        std::fprintf(stderr, "PORT_LITE off 0 0 0 0 session_unavailable\n");
        return nullptr;
    }
    auto s = std::make_unique<State>();
    s->spatial = Exact("GOW3_PORT_NPU_SPATIAL", "1");
    s->fused = s->spatial && fused_decode;
    s->route.prefer_spatial = s->spatial || Exact("GOW3_PORT_LITE_FALLBACK", "sgsr1");
    if (Exact("GOW3_PORT_LITE_INPUT", "960x540")) s->input = vk::Extent2D{960, 540};
    if (Exact("GOW3_PORT_LITE_INPUT", "1280x720")) s->input = vk::Extent2D{1280, 720};
    if (Exact("GOW3_PORT_LITE_INPUT", "1600x900")) s->input = vk::Extent2D{1600, 900};
    s->output = target;
    const auto expected = s->input.height == 540 ? vk::Extent2D{1280, 720}
                                                : vk::Extent2D{1920, 1080};
    if (!s->input.width || target != expected || (s->spatial && s->input.height != 720)) {
        s->Report("off", "unverified_dimensions");
        return nullptr;
    }
    if (!FillDispatch(instance, s->d)) {
        s->Report("error", "unsupported_device");
        return nullptr;
    }
    s->allocator = instance.GetAllocator();
    s->directory = path;
    return std::unique_ptr<LitePass>(new LitePass(std::move(s)));
}

bool LitePass::SpatialFallback() const {
    return state->route.Bypass();
}

void LitePass::Submitted() {
    if (state->pending_job) {
        state->pending_job = false;
        port_sr_kick(state->ctx);
    }
}

void LitePass::SetFrameGeneration(bool enabled) {
    state->suspended.store(enabled);
    Invalidate();
}
void LitePass::Invalidate() {
    state->discontinuity.store(true);
}

LitePass::Result LitePass::Render(Scheduler& scheduler, vk::CommandBuffer cb, vk::ImageView source,
                                  vk::Extent2D input, vk::Extent2D output, bool eligible,
                                  bool srgb, bool swap_rb) {
    auto& s = *state;
    if (s.route.Bypass()) return {};
    ++s.seq;
    // Never resize or destroy resources in flight. Menus, movie transitions and unmatched
    // VideoOut buffers bypass Lite. Returning to the verified pair starts a fresh history.
    if (!eligible || !source || s.suspended.load() || input != s.input || output != s.output) {
        Invalidate();
        s.Report("off", "ineligible_frame");
        return {};
    }
    switch (s.phase.load(std::memory_order_acquire)) {
    case State::Idle:
        s.Start();
        [[fallthrough]];
    case State::Loading:
        s.Report("loading", "pipelines");
        return {};
    case State::Failed:
        s.Report("error", s.failure);
        return {};
    case State::Ready:
        break;
    }
    // A missed deadline keeps the initialized graph and its in-flight slots.
    // Invalidate only the image history. Dispatch collects or discards the
    // old job using the original sequence and ownership rules, without waiting.
    if (s.route.cooling && s.route.BeginProbe(Clock::now())) Invalidate();

    // Stays on the original presentation path during graph preparation. Only the
    // SDK worker builds the graph. Never wait on that worker from the frame loop.
    if (!s.spatial && !s.route.GpuOnly() && !wl_fsr412_lite_prepare_npu(s.ctx) &&
        s.route.WaitForGraph(wl_fsr412_lite_npu_state(s.ctx))) {
        s.Report("loading", "graph");
        return {};
    }
    // Terminal failures only. Cooldown never destroys or recreates the graph.
    // Previously submitted images live until normal timeline retirement.
    if (s.route.UseSpatial()) {
        s.Report("off", s.route.reason);
        // The NPU failed before Convert recorded any commands. The latch above
        // bars subsequent use of ctx. Keep resources if recording ever began,
        // or if cleanup cannot start. Teardown joins this worker in either case.
        if (s.route.CanReleaseUnused(s.initialized, s.dispatched)) {
            s.cleanup_started = pthread_create(&s.cleanup, nullptr, [](void* arg) -> void* {
                static_cast<State*>(arg)->ReleaseResources();
                std::fprintf(stderr, "PORT_LITE_UNUSED_RELEASED\n");
                return nullptr;
            }, &s) == 0;
        }
        return {};
    }
    return s.Dispatch(scheduler, cb, source, srgb, swap_rb);
}

} // namespace Vulkan::HostPasses
#endif
