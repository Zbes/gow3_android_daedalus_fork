// SPDX-License-Identifier: GPL-2.0-or-later
// Synthetic frames only. Exercise the pinned engine on Linux without an Android surface.
#include <array>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <vector>
#include "zerofg/zerofg.h"
#include "../gpu/shadps4/video_core/renderer_vulkan/zerofg_history.h"
#include "../gpu/shadps4/video_core/renderer_vulkan/port_present_copy.h"

namespace {
using zerofg::Status;
constexpr uint32_t width = 160, height = 96, pixels = width * height;
constexpr VkDeviceSize bytes = pixels * sizeof(uint32_t);
constexpr VkFormat source = VK_FORMAT_R8G8B8A8_UNORM;
constexpr VkFormat target = VK_FORMAT_A2B10G10R10_UNORM_PACK32;
constexpr VkImageSubresourceRange color{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};

[[noreturn]] void fail(int line, const char* why, int rc = -1) {
    std::fprintf(stderr, "ZeroFG test failed on line %d: %s (%d)\n", line, why, rc);
    std::exit(1);
}

#define CHECK(test) do { if (!(test)) fail(__LINE__, #test); } while (false)
#define VK(call) do { VkResult rc = (call); if (rc != VK_SUCCESS) fail(__LINE__, #call, rc); } while (false)

struct Surface {
    zerofg::Image image;
    VkDeviceMemory allocation{};
};

struct Test {
    VkInstance instance{};
    VkPhysicalDevice physical{};
    VkDevice device{};
    VkQueue queue{};
    VkCommandPool pool{};
    VkCommandBuffer cmd{};
    VkFence fence{};
    VkBuffer staging{};
    VkDeviceMemory host{};
    uint32_t* data{};
    Surface frame{}, display{};
    std::array<Surface, 2> inputs{};
    std::array<Surface, 3> outputs{};

    VkDeviceMemory allocate(VkMemoryRequirements req, VkMemoryPropertyFlags flags) {
        VkPhysicalDeviceMemoryProperties properties{};
        vkGetPhysicalDeviceMemoryProperties(physical, &properties);
        for (uint32_t i = 0; i < properties.memoryTypeCount; ++i) {
            if (!(req.memoryTypeBits & (1u << i)) ||
                (properties.memoryTypes[i].propertyFlags & flags) != flags) continue;
            VkMemoryAllocateInfo info{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
            info.memoryTypeIndex = i;
            info.allocationSize = req.size;
            VkDeviceMemory result{};
            VK(vkAllocateMemory(device, &info, nullptr, &result));
            return result;
        }
        fail(__LINE__, "no matching memory type");
    }

    void create_surface(Surface& surface, bool output) {
        auto& image = surface.image;
        image.width = width;
        image.height = height;
        image.format = output ? target : source;
        image.usage = output ? VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT
                             : VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        if (&surface == &frame || &surface == &display) image.usage |= VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
        image.creation_facts_known = true;
        VkImageCreateInfo ci{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        ci.imageType = VK_IMAGE_TYPE_2D;
        ci.format = image.format;
        ci.extent = {width, height, 1};
        ci.mipLevels = ci.arrayLayers = 1;
        ci.samples = VK_SAMPLE_COUNT_1_BIT;
        ci.usage = image.usage;
        VK(vkCreateImage(device, &ci, nullptr, &image.image));
        VkMemoryRequirements req{};
        vkGetImageMemoryRequirements(device, image.image, &req);
        surface.allocation = allocate(req, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        VK(vkBindImageMemory(device, image.image, surface.allocation, 0));
        VkImageViewCreateInfo vi{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        vi.image = image.image;
        vi.viewType = VK_IMAGE_VIEW_TYPE_2D;
        vi.format = image.format;
        vi.subresourceRange = color;
        VK(vkCreateImageView(device, &vi, nullptr, &image.view));
    }

    Test() {
        VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
        app.apiVersion = VK_API_VERSION_1_3;
        const char* layer = "VK_LAYER_KHRONOS_validation";
        VkInstanceCreateInfo ii{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
        ii.pApplicationInfo = &app;
        ii.enabledLayerCount = 1;
        ii.ppEnabledLayerNames = &layer;
        VK(vkCreateInstance(&ii, nullptr, &instance));
        uint32_t count = 1;
        VK(vkEnumeratePhysicalDevices(instance, &count, &physical));
        CHECK(count == 1);
        VkPhysicalDeviceProperties props{};
        vkGetPhysicalDeviceProperties(physical, &props);
        std::printf("Vulkan test device: %s\n", props.deviceName);
        CHECK(props.apiVersion >= VK_API_VERSION_1_3 && props.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU);
        vkGetPhysicalDeviceQueueFamilyProperties(physical, &count, nullptr);
        std::vector<VkQueueFamilyProperties> families(count);
        vkGetPhysicalDeviceQueueFamilyProperties(physical, &count, families.data());
        uint32_t family = 0;
        while (family < count && !(families[family].queueFlags & VK_QUEUE_COMPUTE_BIT)) ++family;
        CHECK(family < count);
        float priority = 1.0f;
        VkDeviceQueueCreateInfo qi{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
        qi.queueFamilyIndex = family;
        qi.queueCount = 1;
        qi.pQueuePriorities = &priority;
        VkPhysicalDeviceFeatures features{};
        features.shaderStorageImageExtendedFormats = VK_TRUE;
        VkPhysicalDeviceVulkan13Features features13{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES};
        features13.synchronization2 = features13.maintenance4 = VK_TRUE;
        VkDeviceCreateInfo di{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
        di.pNext = &features13;
        di.pEnabledFeatures = &features;
        di.queueCreateInfoCount = 1;
        di.pQueueCreateInfos = &qi;
        VK(vkCreateDevice(physical, &di, nullptr, &device));
        vkGetDeviceQueue(device, family, 0, &queue);
        VkCommandPoolCreateInfo pi{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
        pi.queueFamilyIndex = family;
        VK(vkCreateCommandPool(device, &pi, nullptr, &pool));
        VkCommandBufferAllocateInfo ai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
        ai.commandPool = pool;
        ai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        ai.commandBufferCount = 1;
        VK(vkAllocateCommandBuffers(device, &ai, &cmd));
        VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        VK(vkCreateFence(device, &fi, nullptr, &fence));
        VkBufferCreateInfo bi{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        bi.size = (inputs.size() + outputs.size()) * bytes;
        bi.usage = VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT;
        VK(vkCreateBuffer(device, &bi, nullptr, &staging));
        VkMemoryRequirements req{};
        vkGetBufferMemoryRequirements(device, staging, &req);
        host = allocate(req, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        VK(vkBindBufferMemory(device, staging, host, 0));
        void* ptr{};
        VK(vkMapMemory(device, host, 0, bi.size, 0, &ptr));
        data = static_cast<uint32_t*>(ptr);
        create_surface(frame, false);
        create_surface(display, false);
        for (auto& in : inputs) create_surface(in, false);
        for (auto& out : outputs) create_surface(out, true);
    }

    ~Test() {
        vkDestroyCommandPool(device, pool, nullptr);
        vkDestroyFence(device, fence, nullptr);
        vkUnmapMemory(device, host);
        vkDestroyBuffer(device, staging, nullptr);
        vkFreeMemory(device, host, nullptr);
        auto release = [&](Surface& surface) {
            vkDestroyImageView(device, surface.image.view, nullptr);
            vkDestroyImage(device, surface.image.image, nullptr);
            vkFreeMemory(device, surface.allocation, nullptr);
        };
        release(display);
        release(frame);
        for (auto& surface : inputs) release(surface);
        for (auto& surface : outputs) release(surface);
        vkDestroyDevice(device, nullptr);
        vkDestroyInstance(instance, nullptr);
    }

    void begin() {
        VkCommandBufferBeginInfo info{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        info.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        VK(vkBeginCommandBuffer(cmd, &info));
    }

    void submit_and_retire() {
        VK(vkEndCommandBuffer(cmd));
        VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
        submit.commandBufferCount = 1;
        submit.pCommandBuffers = &cmd;
        VK(vkQueueSubmit(queue, 1, &submit, fence));
        // Hold both real images and every phase's descriptor set through completion.
        VK(vkWaitForFences(device, 1, &fence, VK_TRUE, 60'000'000'000ull));
        VK(vkResetFences(device, 1, &fence));
        VK(vkResetCommandPool(device, pool, 0));
    }

    void transition(zerofg::Image& image, VkImageLayout next) {
        VkImageMemoryBarrier2 b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER_2};
        b.srcStageMask = b.dstStageMask = VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT;
        b.dstAccessMask = VK_ACCESS_2_MEMORY_READ_BIT | VK_ACCESS_2_MEMORY_WRITE_BIT;
        b.srcAccessMask = image.layout == VK_IMAGE_LAYOUT_UNDEFINED ? 0 : b.dstAccessMask;
        b.srcQueueFamilyIndex = b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        b.oldLayout = image.layout;
        b.newLayout = next;
        b.image = image.image;
        b.subresourceRange = color;
        VkDependencyInfo dep{VK_STRUCTURE_TYPE_DEPENDENCY_INFO};
        dep.imageMemoryBarrierCount = 1;
        dep.pImageMemoryBarriers = &b;
        vkCmdPipelineBarrier2(cmd, &dep);
        image.layout = next;
    }

    static VkBufferImageCopy region(uint32_t i) {
        VkBufferImageCopy r{};
        r.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        r.imageExtent = {width, height, 1};
        r.bufferOffset = i * bytes;
        return r;
    }

    void upload() {
        begin();
        for (uint32_t i = 0; i < inputs.size(); ++i) {
            // The green pattern gives the cut detector spatial contrast. Red
            // and blue change in opposite directions, keeping luma nearly fixed.
            for (uint32_t y = 0; y < height; ++y) {
                for (uint32_t x = 0; x < width; ++x) {
                    const uint32_t green = 28 + 12 * ((3 * (x / 12) + 5 * (y / 9)) % 16);
                    data[i*pixels + y*width + x] = (70 + i*24) | (green << 8) |
                                                    ((174 - i*63) << 16) | 0xff000000u;
                }
            }
            auto& image = frame.image;
            transition(image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
            auto r = region(i);
            vkCmdCopyBufferToImage(cmd, staging, image.image, image.layout, 1, &r);
            transition(image, VK_IMAGE_LAYOUT_GENERAL);
            auto& history = inputs[i].image;
            for (bool initialized : {false, true}) {
                Vulkan::ZeroHistory::Record(cmd, image.image, history.image, initialized,
                    width, height, vkCmdPipelineBarrier2, vkCmdCopyImage);
            }
            history.layout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        }
        for (auto& out : outputs) transition(out.image, VK_IMAGE_LAYOUT_GENERAL);
        submit_and_retire();
    }

    void present_copy() {
        using namespace Vulkan::PortPresent;
        static_assert(Choose(1920,1080,1920,1080,0,0,1920,1080,true)==Transfer::Copy);
        static_assert(Choose(1920,1080,1920,1080,0,0,1920,1080,false)==Transfer::Blit);
        static_assert(Choose(1280,720,1920,1080,0,0,1920,1080,true)==Transfer::Blit);
        static_assert(Choose(1280,720,1920,1200,0,60,1920,1140,true)==Transfer::ClearAndBlit);
        static_assert(Choose(1280,720,1920,1080,0,0,1919,1080,false)==Transfer::ClearAndBlit);
        static_assert(Choose(1280,720,2560,1080,320,0,2240,1080,false)==Transfer::ClearAndBlit);
        begin();
        transition(frame.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
        transition(display.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
        Copy(cmd, frame.image.image, display.image.image, width, height, vkCmdCopyImage);
        transition(display.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
        auto r = region(2);
        vkCmdCopyImageToBuffer(cmd, display.image.image, display.image.layout, staging, 1, &r);
        VkMemoryBarrier host_read{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
        host_read.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        host_read.dstAccessMask = VK_ACCESS_HOST_READ_BIT;
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_HOST_BIT,
                             0, 1, &host_read, 0, nullptr, 0, nullptr);
        submit_and_retire();
        for (uint32_t i = 0; i < pixels; ++i) CHECK(data[2*pixels+i] == data[pixels+i]);
        std::puts("PASS: real RGBA8 output is byte-exact, scaling and generated frames retain blits");
    }

    void verify(uint32_t index, double phase) {
        const auto* out = data + (index + inputs.size()) * pixels;
        uint64_t red = 0, blue = 0;
        for (uint32_t i = 0; i < pixels; ++i) {
            CHECK((out[i] >> 30) == 3);
            red += out[i] & 1023;
            blue += (out[i] >> 20) & 1023;
        }
        const double scale = 255.0 / (pixels * 1023.0);
        std::printf("  phase %.3f, output R %.2f B %.2f\n", phase, red*scale, blue*scale);
        CHECK(std::abs(red*scale - (70 + phase*24)) < 3.0);
        CHECK(std::abs(blue*scale - (174 - phase*63)) < 6.0);
    }

    void run(uint32_t factor) {
        const uint32_t slots = factor == 4 ? 6 : 4;
        zerofg::CreateInfo info;
        info.vulkan = {instance, physical, device, vkGetInstanceProcAddr};
        info.mode = zerofg::Mode::kReallyZero;
        info.backend = zerofg::Backend::kCompat;
        info.frame_context_count = slots;
        info.capabilities.effective_api_version = VK_API_VERSION_1_3;
        info.capabilities.shader_storage_image_extended_formats_enabled = true;
        info.capabilities.maintenance4_enabled = true;
        Status status{};
        CHECK(!zerofg::Interpolator::Create(info, &status) && status == Status::kUnsupported);
        info.capabilities.synchronization2_enabled = true;
        auto fg = zerofg::Interpolator::Create(info, &status);
        CHECK(fg && status == Status::kSuccess);
        CHECK(fg->Resize(width, height, source, target) == Status::kSuccess);

        // Wrap the descriptor ring at least once. Each pair keeps the previous
        // real frame, but the expected interpolation direction reverses.
        uint32_t recorded = 0;
        for (uint32_t pair = 0; recorded <= slots; ++pair) {
            auto& a = inputs[pair & 1].image;
            auto& b = inputs[(pair + 1) & 1].image;
            a.sequence = pair + 1;
            b.sequence = pair + 2;
            begin();
            if (pair == 0) {
                const auto& out = outputs[0].image;
                CHECK(fg->Interpolate(cmd, slots, a, b, 0.5f, out) == Status::kInvalidArgument);
                CHECK(fg->Interpolate(cmd, 0, a, b, 0.0f, out) == Status::kUnsupported);
                CHECK(fg->Interpolate(cmd, 0, a, b, 0.5f, a) == Status::kInvalidArgument);
            }
            for (uint32_t k = 0; k < factor - 1; ++k) {
                VkMemoryBarrier2 barrier{VK_STRUCTURE_TYPE_MEMORY_BARRIER_2};
                barrier.srcStageMask = barrier.dstStageMask = VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT;
                barrier.srcAccessMask = barrier.dstAccessMask =
                    VK_ACCESS_2_MEMORY_READ_BIT | VK_ACCESS_2_MEMORY_WRITE_BIT;
                VkDependencyInfo dep{VK_STRUCTURE_TYPE_DEPENDENCY_INFO};
                dep.memoryBarrierCount = 1;
                dep.pMemoryBarriers = &barrier;
                vkCmdPipelineBarrier2(cmd, &dep);
                const float phase = float(k + 1) / factor;
                CHECK(fg->Interpolate(cmd, recorded % slots, a, b, phase, outputs[k].image) ==
                      Status::kSuccess);
                ++recorded;
            }
            for (uint32_t k = 0; k < factor - 1; ++k) {
                auto& out = outputs[k].image;
                transition(out, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
                auto r = region(k + 2);
                vkCmdCopyImageToBuffer(cmd, out.image, out.layout, staging, 1, &r);
                transition(out, VK_IMAGE_LAYOUT_GENERAL);
            }
            VkMemoryBarrier host_read{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
            host_read.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
            host_read.dstAccessMask = VK_ACCESS_HOST_READ_BIT;
            vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_HOST_BIT,
                                 0, 1, &host_read, 0, nullptr, 0, nullptr);
            submit_and_retire();
            for (uint32_t k = 0; k < factor - 1; ++k) {
                const double phase = double(k + 1) / factor;
                verify(k, pair & 1 ? 1 - phase : phase);
            }
        }
        std::printf("PASS: ZeroFG x%u, %u generated images read back across %u contexts\n",
                    factor, recorded, slots);
    }
};
} // namespace

int main() {
    std::setvbuf(stdout, nullptr, _IONBF, 0);
    Test test;
    test.upload();
    test.present_copy();
    for (uint32_t factor : {2, 3, 4}) test.run(factor);
}
