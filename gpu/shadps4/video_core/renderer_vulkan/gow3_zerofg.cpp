// SPDX-License-Identifier: GPL-2.0-or-later
#if defined(__ANDROID__) && defined(GOW3_PORT_ZEROFG)
#include "video_core/renderer_vulkan/gow3_zerofg.h"
#include "video_core/renderer_vulkan/vk_instance.h"
#include "video_core/renderer_vulkan/vk_scheduler.h"
#include <vk_mem_alloc.h>
#include <zerofg/inline_pacer.h>
#include <zerofg/zerofg.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <pthread.h>

namespace Vulkan {
namespace {
constexpr VkFormat InputFormat = VK_FORMAT_R8G8B8A8_UNORM;
constexpr VkFormat OutputFormat = VK_FORMAT_A2B10G10R10_UNORM_PACK32;
constexpr VkImageLayout Read = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
constexpr VkImageLayout General = VK_IMAGE_LAYOUT_GENERAL;
constexpr VkImageSubresourceRange Range{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
constexpr VkAccessFlags2 AllAccess = VK_ACCESS_2_MEMORY_READ_BIT | VK_ACCESS_2_MEMORY_WRITE_BIT;

void Transition(VkCommandBuffer cmd, VkImage image, VkImageLayout from, VkImageLayout to) {
    VkImageMemoryBarrier2 b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER_2};
    b.srcStageMask = b.dstStageMask = VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT;
    b.srcAccessMask = from == VK_IMAGE_LAYOUT_UNDEFINED ? 0 : AllAccess;
    b.dstAccessMask = AllAccess;
    b.srcQueueFamilyIndex = b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.oldLayout = from;
    b.newLayout = to;
    b.image = image;
    b.subresourceRange = Range;
    VkDependencyInfo dep{VK_STRUCTURE_TYPE_DEPENDENCY_INFO};
    dep.imageMemoryBarrierCount = 1;
    dep.pImageMemoryBarriers = &b;
    VULKAN_HPP_DEFAULT_DISPATCHER.vkCmdPipelineBarrier2(cmd, &dep);
}

// All contexts share motion history. Include indirect dispatch reads as
// well as transfer, storage and sampled accesses between consecutive phases.
void OrderInterpolation(VkCommandBuffer cmd) {
    VkMemoryBarrier2 b{VK_STRUCTURE_TYPE_MEMORY_BARRIER_2};
    b.srcStageMask = b.dstStageMask = VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT;
    b.srcAccessMask = b.dstAccessMask = AllAccess;
    VkDependencyInfo dep{VK_STRUCTURE_TYPE_DEPENDENCY_INFO};
    dep.memoryBarrierCount = 1;
    dep.pMemoryBarriers = &b;
    VULKAN_HPP_DEFAULT_DISPATCHER.vkCmdPipelineBarrier2(cmd, &dep);
}

struct Texture {
    zerofg::Image image{};
    VmaAllocation memory{};
    bool initialized{};

    bool Create(const Instance& instance, u32 width, u32 height, bool output) {
        VkImageCreateInfo ci{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        ci.imageType = VK_IMAGE_TYPE_2D;
        ci.format = output ? OutputFormat : InputFormat;
        ci.extent = {width, height, 1};
        ci.mipLevels = ci.arrayLayers = 1;
        ci.samples = VK_SAMPLE_COUNT_1_BIT;
        ci.tiling = VK_IMAGE_TILING_OPTIMAL;
        ci.usage = output ? VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT
                          : VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        VmaAllocationCreateInfo alloc{};
        alloc.flags = VMA_ALLOCATION_CREATE_WITHIN_BUDGET_BIT;
        alloc.usage = VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE;
        if (vmaCreateImage(instance.GetAllocator(), &ci, &alloc, &image.image, &memory,
                           nullptr) != VK_SUCCESS) {
            image.image = VK_NULL_HANDLE;
            return false;
        }
        image.format = ci.format;
        image.layout = output ? General : Read;
        image.width = width;
        image.height = height;
        image.usage = ci.usage;
        image.creation_facts_known = true;
        VkImageViewCreateInfo vi{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        vi.viewType = VK_IMAGE_VIEW_TYPE_2D;
        vi.image = image.image;
        vi.format = image.format;
        vi.subresourceRange = Range;
        return VULKAN_HPP_DEFAULT_DISPATCHER.vkCreateImageView(instance.GetDevice(), &vi, nullptr,
                                                                 &image.view) == VK_SUCCESS;
    }

    void Release(const Instance& instance) {
        if (image.view) VULKAN_HPP_DEFAULT_DISPATCHER.vkDestroyImageView(
            instance.GetDevice(), image.view, nullptr);
        if (image.image) vmaDestroyImage(instance.GetAllocator(), image.image, memory);
    }
};

u64 NowNs() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count();
}
} // namespace

struct ZeroFg::Batch {
    const Instance& instance;
    const u32 width, height, factor, slots;
    const bool paced;
    enum Stage { Pending, Ready, Failed };
    std::atomic<Stage> stage{Pending};
    pthread_t worker{};
    bool started{};
    std::unique_ptr<zerofg::Interpolator> engine;
    std::array<Texture,2> history;
    std::array<Texture,3> output;
    std::array<u64,6> busy{};
    Scheduler* queue{};
    u64 retire{}, seq{}, last_ns{}, poll_ns{};
    bool previous{};
    u32 slot{}, refresh{};
    zerofg::InlinePacer pacer;
    zerofg::InlinePacer::Plan plan{};

    Batch(const Instance& gpu, u32 w, u32 h, u32 n, bool use_pacer)
        : instance(gpu), width(w), height(h), factor(n), slots(std::max(4u, 2u*(n-1))),
          paced(use_pacer) {
        pacer.SetMultiplier(n);
        started = pthread_create(&worker, nullptr, [](void* arg)->void* {
            auto& b = *static_cast<Batch*>(arg);
            const bool ok = b.Build();
            std::fprintf(stderr, "PORT_ZEROFG %s %ux%u x%u zero_pacer=%d\n",
                         ok ? "ready" : "unavailable", b.width, b.height, b.factor, int(b.paced));
            b.stage.store(ok ? Ready : Failed, std::memory_order_release);
            return nullptr;
        }, this) == 0;
        if (!started) stage.store(Failed);
    }

    ~Batch() {
        if (started) pthread_join(worker, nullptr);
        if (retire && queue && !queue->IsFree(retire)) queue->Wait(retire);
        engine.reset();
        for (auto& t : history) t.Release(instance);
        for (auto& t : output) t.Release(instance);
    }

    bool Build() {
        zerofg::CreateInfo ci{};
        ci.vulkan.instance = instance.GetInstance();
        ci.vulkan.physical_device = instance.GetPhysicalDevice();
        ci.vulkan.device = instance.GetDevice();
        ci.vulkan.get_instance_proc_addr = VULKAN_HPP_DEFAULT_DISPATCHER.vkGetInstanceProcAddr;
        ci.mode = zerofg::Mode::kReallyZero;
        ci.backend = zerofg::Backend::kCompat;
        ci.frame_context_count = slots;
        // SupportsZeroFG checked the device's enabled feature chain before startup.
        ci.capabilities.effective_api_version = VK_API_VERSION_1_3;
        ci.capabilities.synchronization2_enabled = true;
        ci.capabilities.shader_storage_image_extended_formats_enabled = true;
        VkFormatProperties props{};
        VULKAN_HPP_DEFAULT_DISPATCHER.vkGetPhysicalDeviceFormatProperties(
            ci.vulkan.physical_device, OutputFormat, &props);
        if (!(props.optimalTilingFeatures & VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT))
            return false;
        engine = zerofg::Interpolator::Create(ci);
        if (!engine || engine->Resize(width, height, InputFormat, OutputFormat) !=
                           zerofg::Status::kSuccess) return false;
        for (auto& t : history)
            if (!t.Create(instance, width, height, false)) return false;
        for (u32 i = 0; i < factor - 1; ++i)
            if (!output[i].Create(instance, width, height, true)) return false;
        return true;
    }

    void UpdateRefresh(u64 now) {
        if (!paced || now < poll_ns) return;
        poll_ns = now + 250000000;
        unsigned hz = 0;
        if (const char* path = std::getenv("GOW3_PORT_PAIR_HZ")) {
            if (auto* stream = std::fopen(path, "r")) {
                if (std::fscanf(stream, "%4u", &hz) != 1) hz = 0;
                std::fclose(stream);
            }
        }
        if (!hz) {
            if (const char* s = std::getenv("GOW3_DISPLAY_HZ")) hz = std::strtoul(s, nullptr, 10);
        }
        if (hz < 24 || hz > 480 || hz == refresh) return;
        refresh = hz;
        pacer.Reset();
        // SurfaceControl exposes the app's active refresh here, not scanout
        // timestamps. Use a local grid and only relative offsets on delivery.
        pacer.ObserveVsync((1000000000ull + hz/2) / hz, now);
        std::fprintf(stderr, "PORT_ZEROFG pacer estimated_hz=%u\n", refresh);
    }

    int Record(Scheduler& scheduler, vk::Image frame, vk::Semaphore ready, u64 tick,
               u32 available, bool reset_history) {
        queue = &scheduler;
        const u64 now = NowNs();
        if (reset_history || now <= last_ns || now - last_ns > 100000000) {
            previous = false;
            pacer.Reset();
        }
        last_ns = now;
        UpdateRefresh(now);
        plan = pacer.PlanPair(now, now, std::max(1u, available));
        const u32 count = previous && plan.count ? plan.count - 1 : 0;
        // The 1.3 engine advances its internal descriptor ring once per actual
        // Interpolate, not once per source frame. Never race the GPU after a skip.
        for (u32 i = 0; i < count; ++i) {
            const u64 in_flight = busy[(slot+i)%slots];
            if (in_flight && !scheduler.IsFree(in_flight)) {
                previous = false;
                pacer.Reset();
                return 0;
            }
        }
        const VkCommandBuffer cmd = scheduler.CommandBuffer();
        auto& cur = history[seq & 1];
        auto& prev = history[(seq & 1) ^ 1];
        cur.image.sequence = ++seq;
        Transition(cmd, frame, General, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
        Transition(cmd, cur.image.image, cur.initialized ? Read : VK_IMAGE_LAYOUT_UNDEFINED,
                   VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
        VkImageCopy copy{};
        copy.srcSubresource = copy.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        copy.extent = {width, height, 1};
        VULKAN_HPP_DEFAULT_DISPATCHER.vkCmdCopyImage(
            cmd, frame, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, cur.image.image,
            VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
        Transition(cmd, cur.image.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, Read);
        Transition(cmd, frame, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, General);
        cur.initialized = previous = true;

        int generated = 0;
        for (u32 i = 0; i < count; ++i) {
            auto& dst = output[i];
            if (!dst.initialized) {
                Transition(cmd, dst.image.image, VK_IMAGE_LAYOUT_UNDEFINED, General);
                dst.initialized = true;
            }
            OrderInterpolation(cmd);
            const float phase = std::clamp(plan.outputs[i].phase, 0.001f, 0.999f);
            const auto rc = engine->Interpolate(cmd, slot, prev.image, cur.image, phase, dst.image);
            if (rc != zerofg::Status::kSuccess) {
                std::fprintf(stderr, "PORT_ZEROFG interpolate_failed=%d\n", int(rc));
                // A call may already have recorded commands. Submit and retire
                // them before allowing teardown or the ordinary real-frame path.
                generated = -1;
                break;
            }
            busy[slot] = scheduler.CurrentTick();
            slot = (slot+1)%slots;
            ++generated;
        }
        scheduler.InvalidateGraphicsBindings();
        SubmitInfo info{};
        info.AddWait(ready, tick);
        retire = scheduler.CurrentTick();
        scheduler.Flush(info);
        return generated;
    }
};

ZeroFg::ZeroFg(const Instance& gpu, u32 n, bool pacer)
    : instance(gpu), factor(n), paced(pacer) {}
ZeroFg::~ZeroFg() = default;

int ZeroFg::Process(Scheduler& scheduler, vk::Image frame, u32 width, u32 height,
                    vk::Semaphore ready, u64 tick, u32 available, bool reset_history) {
    if (width < 64 || height < 64 || width > 4096 || height > 2160) return -1;
    if (batch && batch->stage.load(std::memory_order_acquire) == Batch::Pending) return 0;
    if (!batch || batch->width != width || batch->height != height) {
        batch.reset();
        batch = std::make_unique<Batch>(instance, width, height, factor, paced);
        return 0;
    }
    if (batch->stage.load(std::memory_order_acquire) != Batch::Ready) return -1;
    return batch->Record(scheduler, frame, ready, tick, available, reset_history);
}

vk::Image ZeroFg::Output(u32 index) const {
    return vk::Image{batch->output[index].image.image};
}

void ZeroFg::Submitted(u64 tick) {
    batch->retire = std::max(batch->retire, tick);
}

u64 ZeroFg::OffsetNs(u32 index) const {
    if (!paced || !batch || index >= batch->plan.count) return 0;
    const auto& outputs = batch->plan.outputs;
    return outputs[index].present_ns - outputs[0].present_ns;
}
} // namespace Vulkan
#endif
