// SPDX-License-Identifier: GPL-2.0-or-later
// No app data or display required. Run on a Vulkan 1.3 software device with validation.
#define VULKAN_HPP_NO_CONSTRUCTORS
#define VULKAN_HPP_NO_EXCEPTIONS
#include <cassert>
#include <cstdint>
#include <cstdio>
#include "video_core/renderer_vulkan/vk_port_sync.h"
#include "video_core/renderer_vulkan/vk_port_layers.h"
#include "video_core/texture_cache/port_texture_refresh.h"

using namespace Vulkan;
static void Check(VkResult result) { assert(result == VK_SUCCESS); }

struct Batch {
    std::array<vk::Semaphore, 4> wait_semas{}, signal_semas{};
    std::array<uint64_t, 4> wait_ticks{}, signal_ticks{};
    vk::Fence fence{};
    uint32_t num_wait_semas{}, num_signal_semas{};
};

int main() {
    constexpr auto api = VK_API_VERSION_1_3;
    assert(PortSync::Enabled("sync2", api, true, true, true));
    assert(!PortSync::Enabled(nullptr, api, true, true, true));
    assert(!PortSync::Enabled("classic", api, true, true, true));
    assert(!PortSync::Enabled("sync2", VK_API_VERSION_1_2, true, true, true));
    assert(!PortSync::Enabled("sync2", api, false, true, true));
    assert(!PortSync::Enabled("sync2", api, true, false, true));
    assert(!PortSync::Enabled("sync2", api, true, true, false));
    using PortLayers::Shared;
    static_assert(Shared({1,0,1},{8,7,8}) == 1);
    static_assert(Shared({8,3,2},{8,1,5}) == 2);
    static_assert(Shared({8,6,8},{8,0,8}) == 2);
    static_assert(Shared({8,0,8},{8,8,1}) == 0);
    static_assert(Shared({8,~0u,1},{8,0,1}) == 0);
    using namespace VideoCore::PortTexture;
    for (unsigned m = 0; m < 64; ++m)
        assert(RefreshOverlap(m&1,m&2,m&4,m&8,m&16,m&32) == (m == 3));
    assert(!CanSkipByCpuHash(true,true) && CanSkipByCpuHash(true,false) && CanSkipByCpuHash(false,true));

    struct Layout {
        struct { bool is_block=true, is_depth=false; } props;
        struct { unsigned levels=9, layers=1; } resources;
        unsigned num_samples=1;
        struct { unsigned offset=0; } mips_layout[2];
    };
    Layout single{}, array{};
    array.resources.layers=8;
    single.mips_layout[1].offset=512*512; // BC3 16 bytes per 4x4 block
    array.mips_layout[1].offset=8*512*512;
    for (unsigned m=0; m<32; ++m) {
        assert(SeparateMipLayouts(single,array,m&1,m&2,m&4,m&8,m&16)==(m==3));
        assert(SeparateMipLayouts(array,single,m&1,m&2,m&4,m&8,m&16)==(m==3));
    }
    auto split=[&](Layout alt) {
        return SeparateMipLayouts(single,alt,true,true,false,false,false);
    };
    assert(!split(single));
    Layout alt=array;
    alt.resources.levels=1; assert(!split(alt));
    alt=array; alt.props.is_block=false; assert(!split(alt));
    alt=array; alt.props.is_depth=true; assert(!split(alt));
    alt=array; alt.num_samples=4; assert(!split(alt));
    alt=array; alt.mips_layout[1].offset=512*512; assert(!split(alt));
    std::puts("PASS: BC3 512x512 single/array mip layout isolation in both directions");

    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.apiVersion=api;
    VkInstanceCreateInfo ci{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    ci.pApplicationInfo=&app;
    VkInstance instance{};
    Check(vkCreateInstance(&ci,nullptr,&instance));
    uint32_t count=1;
    VkPhysicalDevice gpu{};
    Check(vkEnumeratePhysicalDevices(instance,&count,&gpu));
    VkPhysicalDeviceProperties properties;
    vkGetPhysicalDeviceProperties(gpu,&properties);
    assert(properties.apiVersion>=api);
    std::printf("Testing %s\n",properties.deviceName);
    float priority=1;
    VkDeviceQueueCreateInfo queue_info{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    queue_info.queueCount=1;
    queue_info.pQueuePriorities=&priority;
    VkPhysicalDeviceVulkan12Features f12{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES};
    f12.timelineSemaphore=true;
    VkPhysicalDeviceVulkan13Features f13{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES};
    f13.synchronization2=true;
    f13.pNext=&f12;
    VkDeviceCreateInfo device_info{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
    device_info.pNext=&f13;
    device_info.queueCreateInfoCount=1;
    device_info.pQueueCreateInfos=&queue_info;
    VkDevice device{};
    Check(vkCreateDevice(gpu,&device_info,nullptr,&device));
    VkQueue queue{};
    vkGetDeviceQueue(device,0,0,&queue);
    VkCommandPoolCreateInfo pool_info{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    VkCommandPool pool{};
    Check(vkCreateCommandPool(device,&pool_info,nullptr,&pool));
    VkCommandBufferAllocateInfo cb_info{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    cb_info.commandPool=pool;
    cb_info.commandBufferCount=2;
    VkCommandBuffer cmd[2]{};
    Check(vkAllocateCommandBuffers(device,&cb_info,cmd));
    VkPhysicalDeviceMemoryProperties types;
    vkGetPhysicalDeviceMemoryProperties(gpu,&types);
    auto allocate=[&](VkMemoryRequirements req, VkMemoryPropertyFlags flags) {
        uint32_t i=0;
        while(i<types.memoryTypeCount && (!(req.memoryTypeBits & (1u<<i)) ||
              (types.memoryTypes[i].propertyFlags & flags) != flags)) ++i;
        assert(i<types.memoryTypeCount);
        VkMemoryAllocateInfo info{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        info.memoryTypeIndex=i;
        info.allocationSize=req.size;
        VkDeviceMemory mem{};
        Check(vkAllocateMemory(device,&info,nullptr,&mem));
        return mem;
    };
    VkImageCreateInfo im{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    im.imageType=VK_IMAGE_TYPE_2D;
    im.format=VK_FORMAT_R8G8B8A8_UNORM;
    im.extent={4,4,1};
    im.mipLevels=1;
    im.arrayLayers=8;
    im.samples=VK_SAMPLE_COUNT_1_BIT;
    im.usage=VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    VkImage image{};
    Check(vkCreateImage(device,&im,nullptr,&image));
    VkMemoryRequirements req;
    vkGetImageMemoryRequirements(device,image,&req);
    auto mem=allocate(req,0);
    Check(vkBindImageMemory(device,image,mem,0));
    VkBufferCreateInfo buf{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    buf.size=8*4*4*4;
    buf.usage=VK_BUFFER_USAGE_TRANSFER_DST_BIT;
    VkBuffer buffer{};
    Check(vkCreateBuffer(device,&buf,nullptr,&buffer));
    vkGetBufferMemoryRequirements(device,buffer,&req);
    auto host=allocate(req,VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT|VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    Check(vkBindBufferMemory(device,buffer,host,0));

    VkSemaphore binary{}, timeline{};
    VkSemaphoreCreateInfo sem{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
    Check(vkCreateSemaphore(device,&sem,nullptr,&binary));
    VkSemaphoreTypeCreateInfo timeline_type{VK_STRUCTURE_TYPE_SEMAPHORE_TYPE_CREATE_INFO};
    timeline_type.semaphoreType=VK_SEMAPHORE_TYPE_TIMELINE;
    sem.pNext=&timeline_type;
    Check(vkCreateSemaphore(device,&sem,nullptr,&timeline));
    VkFenceCreateInfo fence_info{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    VkFence fence{};
    Check(vkCreateFence(device,&fence_info,nullptr,&fence));
    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    Check(vkBeginCommandBuffer(cmd[0],&begin));
    constexpr auto transfer=vk::PipelineStageFlagBits::eTransfer;
    constexpr auto write=vk::AccessFlagBits::eTransferWrite;
    constexpr auto read=vk::AccessFlagBits::eTransferRead;
    vk::ImageMemoryBarrier barrier{
        .dstAccessMask=write, .oldLayout=vk::ImageLayout::eUndefined,
        .newLayout=vk::ImageLayout::eTransferDstOptimal,
        .srcQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED,.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED,
        .image=image,.subresourceRange={vk::ImageAspectFlagBits::eColor,0,1,0,8}};
    PortSync::Barrier(false,cmd[0],vk::PipelineStageFlagBits::eAllCommands,transfer,{},{},{},barrier);
    VkClearColorValue green{{0.f,1.f,0.f,1.f}}, red{{1.f,0.f,0.f,1.f}};
    VkImageSubresourceRange all{VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,8};
    vkCmdClearColorImage(cmd[0],image,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,&green,1,&all);
    vk::MemoryBarrier clear_done{.srcAccessMask=write,.dstAccessMask=write};
    PortSync::Barrier(true,cmd[0],transfer,transfer,vk::DependencyFlagBits::eByRegion,clear_done,{},{});
    VkImageSubresourceRange last{VK_IMAGE_ASPECT_COLOR_BIT,0,1,7,Shared({1,0,1},{8,7,8})};
    vkCmdClearColorImage(cmd[0],image,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,&red,1,&last);
    Check(vkEndCommandBuffer(cmd[0]));
    Batch first{};
    first.num_signal_semas=2;
    first.signal_semas[0]=binary;
    first.signal_semas[1]=timeline;
    first.signal_ticks[1]=17;
    assert(PortSync::Submit(queue,cmd[0],first)==vk::Result::eSuccess);

    Check(vkBeginCommandBuffer(cmd[1],&begin));
    barrier.oldLayout=vk::ImageLayout::eTransferDstOptimal;
    barrier.newLayout=vk::ImageLayout::eTransferSrcOptimal;
    barrier.srcAccessMask=write;
    barrier.dstAccessMask=read;
    barrier.subresourceRange.layerCount=7;
    std::array pair{barrier,barrier};
    pair[1].subresourceRange.baseArrayLayer=7;
    pair[1].subresourceRange.layerCount=1;
    PortSync::Barrier(true,cmd[1],transfer,transfer,{},{},{},pair);
    VkBufferImageCopy copy{};
    copy.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,8};
    copy.imageExtent=im.extent;
    vkCmdCopyImageToBuffer(cmd[1],image,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,buffer,1,&copy);
    vk::MemoryBarrier visible{.srcAccessMask=write,.dstAccessMask=vk::AccessFlagBits::eHostRead};
    PortSync::Barrier(true,cmd[1],transfer,vk::PipelineStageFlagBits::eHost,{},visible,{},{});
    Check(vkEndCommandBuffer(cmd[1]));
    Batch second{};
    second.num_wait_semas=2;
    second.wait_semas[0]=binary;
    second.wait_semas[1]=timeline;
    second.wait_ticks[1]=17;
    second.num_signal_semas=1;
    second.signal_semas[0]=timeline;
    second.signal_ticks[0]=21;
    second.fence=fence;
    assert(PortSync::Submit(queue,cmd[1],second)==vk::Result::eSuccess);
    Check(vkWaitForFences(device,1,&fence,true,5000000000ull));
    uint64_t value=0;
    Check(vkGetSemaphoreCounterValue(device,timeline,&value));
    assert(value==21);
    void* ptr{};
    Check(vkMapMemory(device,host,0,buf.size,0,&ptr));
    auto pixel=static_cast<uint32_t*>(ptr);
    for (int i=0;i<128;++i) assert(pixel[i] == (i<112 ? 0xff00ff00u : 0xff0000ffu));
    vkUnmapMemory(device,host);
    Check(vkDeviceWaitIdle(device));
    vkDestroyFence(device,fence,nullptr);
    vkDestroySemaphore(device,binary,nullptr);
    vkDestroySemaphore(device,timeline,nullptr);
    vkDestroyCommandPool(device,pool,nullptr);
    vkDestroyImage(device,image,nullptr);
    vkDestroyBuffer(device,buffer,nullptr);
    vkFreeMemory(device,mem,nullptr);
    vkFreeMemory(device,host,nullptr);
    vkDestroyDevice(device,nullptr);
    vkDestroyInstance(instance,nullptr);
    std::puts("PASS: Vulkan 1.3 Sync2 timeline, binary wait, fence, eight-layer RGBA readback and fallback");
}
