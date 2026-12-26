// SPDX-License-Identifier: GPL-3.0-or-later
// Execute the staged Lite SDR path on lavapipe, with no app, game, QNN or display.
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "fsr412_lite.h"
#include "fsr4_qnn.h"

#define REQUIRE(test) do { if (!(test)) { \
    fprintf(stderr, "failed at %d: %s\n", __LINE__, #test); exit(1); \
} } while (0)
#define VK(expr) do { VkResult vr = (expr); if (vr != VK_SUCCESS) { \
    fprintf(stderr, "%s returned %d\n", #expr, vr); exit(1); \
} } while (0)

// Fail closed if the test ever tries an HTP operation.
wl_fsr4_qnn *wl_fsr4_qnn_init_wpack_layout(const char *a, const char *b, const char *c,
    const char *e, const char *f, size_t bytes, const uint64_t in[2], const uint64_t out[2]) { abort(); }
void *wl_fsr4_qnn_ahb(const wl_fsr4_qnn *q) { abort(); }
void *wl_fsr4_qnn_mapped(const wl_fsr4_qnn *q) { abort(); }
int wl_fsr4_qnn_exec_offsets_zc(wl_fsr4_qnn *q, int slot, uint64_t a, uint32_t b,
    uint64_t c, uint32_t e, int z, double *t) { abort(); }
int wl_fsr4_qnn_set_power_mode(wl_fsr4_qnn *q, const char *mode) { abort(); }
const char *wl_fsr4_qnn_last_error(void) { abort(); }
void wl_fsr4_qnn_free(wl_fsr4_qnn *q) { abort(); }

// A single command buffer, completely retired by a real queue wait.
uint64_t vka_rp_fence(void) { return 1; }
uint64_t vka_done(void) { return 0; }
void vka_after(uint64_t fence, void (*fn)(void *), void *arg) { abort(); }

void test_attach_slots(WlFsr412Lite *c);
void test_complete_slot(WlFsr412Lite *c, unsigned seq);
void test_detach_slots(WlFsr412Lite *c);

static WlVkDispatch d;
static VkCommandBuffer cb;
static unsigned dispatches;
static VKAPI_ATTR void VKAPI_CALL count_dispatch(VkCommandBuffer cmd,
    uint32_t x, uint32_t y, uint32_t z) {
    REQUIRE(x && y && z);
    ++dispatches;
    vkCmdDispatch(cmd, x, y, z);
}

static void start(void) {
    VkApplicationInfo ai = {.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO, .apiVersion=VK_API_VERSION_1_3};
    VkInstanceCreateInfo ic = {.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .pApplicationInfo=&ai};
    VK(vkCreateInstance(&ic, NULL, &d.instance));
    uint32_t n = 1;
    VK(vkEnumeratePhysicalDevices(d.instance, &n, &d.phys_dev));
    REQUIRE(n == 1);
    VkPhysicalDeviceVulkan11Properties sub = {.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_1_PROPERTIES};
    VkPhysicalDeviceProperties2 props = {.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2, .pNext=&sub};
    vkGetPhysicalDeviceProperties2(d.phys_dev, &props);
    fprintf(stderr, "Vulkan device: %s\n", props.properties.deviceName);
    REQUIRE(props.properties.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU);
    REQUIRE(props.properties.apiVersion >= VK_API_VERSION_1_3);
    VkPhysicalDeviceVulkan13Features f13 = {.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES};
    VkPhysicalDeviceVulkan12Features f12 = {.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES, .pNext=&f13};
    VkPhysicalDeviceFeatures2 f = {.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2, .pNext=&f12};
    vkGetPhysicalDeviceFeatures2(d.phys_dev, &f);
    REQUIRE(f.features.shaderStorageImageWriteWithoutFormat);
    REQUIRE(f12.shaderFloat16 && f13.shaderIntegerDotProduct);
    REQUIRE((sub.subgroupSupportedStages & VK_SHADER_STAGE_COMPUTE_BIT) &&
            (sub.subgroupSupportedOperations & VK_SUBGROUP_FEATURE_QUAD_BIT));
    d.has_f16 = f12.shaderFloat16;
    d.has_int_dot = f13.shaderIntegerDotProduct;
    d.has_compute_derivs = 1; // Same compute subgroup quad requirement as SupportsPortLite.
    VkQueueFamilyProperties qp;
    n = 1;
    vkGetPhysicalDeviceQueueFamilyProperties(d.phys_dev, &n, &qp);
    REQUIRE(n && (qp.queueFlags & VK_QUEUE_COMPUTE_BIT));
    const float priority = 1;
    VkDeviceQueueCreateInfo qi = {.sType=VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,
        .queueCount=1, .pQueuePriorities=&priority};
    VkDeviceCreateInfo dc = {.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,
        .pNext=&f, .queueCreateInfoCount=1, .pQueueCreateInfos=&qi};
    VK(vkCreateDevice(d.phys_dev, &dc, NULL, &d.device));
    d.CmdDispatch = count_dispatch;
    d.GetPhysicalDeviceProperties = vkGetPhysicalDeviceProperties;
    d.GetPhysicalDeviceProperties2 = vkGetPhysicalDeviceProperties2;
    d.GetPhysicalDeviceMemoryProperties = vkGetPhysicalDeviceMemoryProperties;
    d.GetPhysicalDeviceFormatProperties = vkGetPhysicalDeviceFormatProperties;
    d.GetPhysicalDeviceQueueFamilyProperties = vkGetPhysicalDeviceQueueFamilyProperties;
    d.GetDeviceProcAddr = vkGetDeviceProcAddr;
    d.CreateBuffer = vkCreateBuffer;
    d.DestroyBuffer = vkDestroyBuffer;
    d.GetBufferMemoryRequirements = vkGetBufferMemoryRequirements;
    d.BindBufferMemory = vkBindBufferMemory;
    d.GetBufferDeviceAddress = vkGetBufferDeviceAddress;
    d.AllocateMemory = vkAllocateMemory;
    d.FreeMemory = vkFreeMemory;
    d.MapMemory = vkMapMemory;
    d.UnmapMemory = vkUnmapMemory;
    d.CreateImage = vkCreateImage;
    d.DestroyImage = vkDestroyImage;
    d.GetImageMemoryRequirements = vkGetImageMemoryRequirements;
    d.BindImageMemory = vkBindImageMemory;
    d.CreateImageView = vkCreateImageView;
    d.DestroyImageView = vkDestroyImageView;
    d.CreateSampler = vkCreateSampler;
    d.DestroySampler = vkDestroySampler;
    d.CreateShaderModule = vkCreateShaderModule;
    d.DestroyShaderModule = vkDestroyShaderModule;
    d.CreateDescriptorSetLayout = vkCreateDescriptorSetLayout;
    d.DestroyDescriptorSetLayout = vkDestroyDescriptorSetLayout;
    d.CreateDescriptorPool = vkCreateDescriptorPool;
    d.DestroyDescriptorPool = vkDestroyDescriptorPool;
    d.AllocateDescriptorSets = vkAllocateDescriptorSets;
    d.UpdateDescriptorSets = vkUpdateDescriptorSets;
    d.CmdBindDescriptorSets = vkCmdBindDescriptorSets;
    d.CreatePipelineLayout = vkCreatePipelineLayout;
    d.DestroyPipelineLayout = vkDestroyPipelineLayout;
    d.CreateComputePipelines = vkCreateComputePipelines;
    d.DestroyPipeline = vkDestroyPipeline;
    d.CmdBindPipeline = vkCmdBindPipeline;
    d.CmdPushConstants = vkCmdPushConstants;
    d.CmdPipelineBarrier = vkCmdPipelineBarrier;
    d.CmdPipelineBarrier2 = vkCmdPipelineBarrier2;
    d.CmdClearColorImage = vkCmdClearColorImage;
    d.CmdFillBuffer = vkCmdFillBuffer;
    d.CmdCopyBuffer = vkCmdCopyBuffer;
    d.CmdCopyImageToBuffer = vkCmdCopyImageToBuffer;
    d.CmdCopyBufferToImage = vkCmdCopyBufferToImage;
    d.CmdBlitImage = vkCmdBlitImage;
    d.CmdCopyImage = vkCmdCopyImage;
    d.DeviceWaitIdle = vkDeviceWaitIdle;
    d.CreateEvent = vkCreateEvent;
    d.DestroyEvent = vkDestroyEvent;
    d.SetEvent = vkSetEvent;
    d.ResetEvent = vkResetEvent;
    d.GetEventStatus = vkGetEventStatus;
    d.CmdSetEvent = vkCmdSetEvent;
    d.CmdResetEvent = vkCmdResetEvent;
    d.CmdWaitEvents = vkCmdWaitEvents;
    d.CreateQueryPool = vkCreateQueryPool;
    d.DestroyQueryPool = vkDestroyQueryPool;
    d.CmdResetQueryPool = vkCmdResetQueryPool;
    d.CmdWriteTimestamp = vkCmdWriteTimestamp;
    d.GetQueryPoolResults = vkGetQueryPoolResults;
}

static VkDeviceMemory allocate(VkMemoryRequirements req, VkMemoryPropertyFlags need) {
    VkPhysicalDeviceMemoryProperties m;
    vkGetPhysicalDeviceMemoryProperties(d.phys_dev, &m);
    uint32_t i = 0;
    while (i < m.memoryTypeCount && (!(req.memoryTypeBits & (1u << i)) ||
        (m.memoryTypes[i].propertyFlags & need) != need)) ++i;
    REQUIRE(i < m.memoryTypeCount);
    VkMemoryAllocateInfo info = {.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,
        .allocationSize=req.size, .memoryTypeIndex=i};
    VkDeviceMemory mem;
    VK(vkAllocateMemory(d.device, &info, NULL, &mem));
    return mem;
}

typedef struct {
    VkImage image;
    VkImageView view;
    VkDeviceMemory memory;
    VkImageUsageFlags usage;
    WlFsr4ImageRef ref;
} Image;

static const VkImageSubresourceRange range = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
static void transition(Image *im, VkImageLayout to) {
    VkImageMemoryBarrier b = {.sType=VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER,
        .image=im->image, .subresourceRange=range,
        .srcQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED, .dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED,
        .oldLayout=im->ref.vk_layout, .newLayout=to,
        .srcAccessMask=im->ref.vk_layout ? VK_ACCESS_MEMORY_WRITE_BIT : 0,
        .dstAccessMask=VK_ACCESS_MEMORY_WRITE_BIT | VK_ACCESS_MEMORY_READ_BIT};
    vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
                         0, 0, NULL, 0, NULL, 1, &b);
    im->ref.vk_layout = to;
}

static Image make_image(VkFormat fmt, unsigned w, unsigned h, int output) {
    Image im = {.usage=VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT};
    im.usage |= VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    if (output) im.usage |= VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    VkImageCreateInfo ci = {.sType=VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO,
        .imageType=VK_IMAGE_TYPE_2D, .format=fmt, .extent={w,h,1}, .mipLevels=1,
        .arrayLayers=1, .samples=VK_SAMPLE_COUNT_1_BIT, .usage=im.usage};
    VK(vkCreateImage(d.device, &ci, NULL, &im.image));
    VkMemoryRequirements req;
    vkGetImageMemoryRequirements(d.device, im.image, &req);
    im.memory = allocate(req, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    VK(vkBindImageMemory(d.device, im.image, im.memory, 0));
    VkImageViewCreateInfo vi = {.sType=VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO,
        .image=im.image, .viewType=VK_IMAGE_VIEW_TYPE_2D, .format=fmt, .subresourceRange=range};
    VK(vkCreateImageView(d.device, &vi, NULL, &im.view));
    im.ref = (WlFsr4ImageRef){(uintptr_t)im.image, (uintptr_t)im.view, fmt, 0, w, h, VK_IMAGE_ASPECT_COLOR_BIT};
    transition(&im, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
    return im;
}

int main(int argc, char **argv) {
    REQUIRE(argc == 2);
    start();
    WlFsr412Lite *ctx = wl_fsr412_lite_create(&d, argv[1], "balanced", 0, 1);
    REQUIRE(ctx);
    if (!wl_fsr412_lite_is_gpu_ready(ctx))
        fprintf(stderr, "Lite creation failed: %s\n", wl_fsr412_lite_fail_reason(ctx));
    REQUIRE(wl_fsr412_lite_is_gpu_ready(ctx));

    VkCommandPool pool;
    VkCommandPoolCreateInfo pci = {.sType=VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    VK(vkCreateCommandPool(d.device, &pci, NULL, &pool));
    VkCommandBufferAllocateInfo ac = {.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,
        .commandPool=pool, .commandBufferCount=1};
    VK(vkAllocateCommandBuffers(d.device, &ac, &cb));
    VkCommandBufferBeginInfo begin = {.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    VK(vkBeginCommandBuffer(cb, &begin));

    enum { W=1280, H=720, OW=1920, OH=1080 };
    const VkFormat fp16 = VK_FORMAT_R16G16B16A16_SFLOAT;
    Image images[] = {make_image(fp16, W, H, 0), make_image(VK_FORMAT_R32_SFLOAT, W, H, 0),
                      make_image(VK_FORMAT_R16G16_SFLOAT, W, H, 0), make_image(fp16, OW, OH, 1)};
    Image *color = &images[0], *depth = &images[1], *motion = &images[2], *out = &images[3];
    VkBuffer buffer;
    const VkDeviceSize offset = W * H * 8;
    VkBufferCreateInfo bi = {.sType=VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO,
        .size=offset + OW * OH * 8, .usage=VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT};
    VK(vkCreateBuffer(d.device, &bi, NULL, &buffer));
    VkMemoryRequirements req;
    vkGetBufferMemoryRequirements(d.device, buffer, &req);
    VkDeviceMemory host = allocate(req, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    VK(vkBindBufferMemory(d.device, buffer, host, 0));
    void *mapped;
    VK(vkMapMemory(d.device, host, 0, VK_WHOLE_SIZE, 0, &mapped));
    _Float16 *src = mapped;
    // Two contrasting halves, with fine detail. Output starts black.
    for (int y=0; y<H; ++y) for (int x=0; x<W; ++x) {
        const float v = (x < W/2 ? 0.08f : 0.75f) + ((x ^ y) & 4 ? 0.04f : 0.0f);
        *src++ = v; *src++ = v; *src++ = v; *src++ = 1;
    }
    VkBufferImageCopy copy = {.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1}, .imageExtent={W,H,1}};
    vkCmdCopyBufferToImage(cb, buffer, color->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
    for (unsigned i=0; i<4; ++i) {
        VkClearColorValue clear = {.float32={i==1 ? 0.5f : 0}};
        if (i) vkCmdClearColorImage(cb, images[i].image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, &clear, 1, &range);
        transition(&images[i], i ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_GENERAL);
    }
    WlFsr4FrameDesc frame = {.seq=1, .color=color->ref, .depth=depth->ref, .motion=motion->ref,
        .output=out->ref, .render_w=W, .render_h=H, .output_w=OW, .output_h=OH,
        .mv_scale_x=1, .mv_scale_y=1, .pre_exposure=1, .frame_time_ms=16.67f,
        .flags=WLFSR4_FLAG_COLOR_ONLY | WLFSR4_FLAG_RESET};
    int used = -1;
    uint64_t frames = 0;
    const char *why = NULL;
    int rc = wl_fsr412_lite_dispatch(ctx, cb, &frame, color->image, fp16, W,H,
        depth->image, depth->ref.vk_format, motion->image, motion->ref.vk_format,
        VK_NULL_HANDLE, VK_FORMAT_UNDEFINED, out->image, fp16, out->usage, OW,OH,
        0, 0.0f, &used, NULL, NULL, &frames, &why);
    fprintf(stderr, "Lite rc=%d reason=%s dispatches=%u\n", rc, why ? why : "(none)", dispatches);
    REQUIRE(rc == 2 && !used && frames == 1 && why && !strcmp(why, "ok_fsr412_lite_gpu"));
    REQUIRE(dispatches == 11 || dispatches == 12); // SDR can omit the exposure pass.
    transition(out, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
    copy.bufferOffset = offset;
    copy.imageExtent = (VkExtent3D){OW, OH, 1};
    vkCmdCopyImageToBuffer(cb, out->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, buffer, 1, &copy);
    VkMemoryBarrier barrier = {.sType=VK_STRUCTURE_TYPE_MEMORY_BARRIER,
        .srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT, .dstAccessMask=VK_ACCESS_HOST_READ_BIT};
    vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_HOST_BIT,
                         0, 1, &barrier, 0, NULL, 0, NULL);
    VK(vkEndCommandBuffer(cb));
    VkQueue queue;
    vkGetDeviceQueue(d.device, 0, 0, &queue);
    VkSubmitInfo submit = {.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO, .commandBufferCount=1, .pCommandBuffers=&cb};
    VK(vkQueueSubmit(queue, 1, &submit, VK_NULL_HANDLE));
    VK(vkQueueWaitIdle(queue));
    const _Float16 *rgb = (const _Float16 *)((const char *)mapped + offset);
    double means[2] = {0};
    for (int i=0; i<OW*OH; ++i) for (int ch=0; ch<3; ++ch) {
        float v = rgb[4*i+ch];
        REQUIRE(isfinite(v));
        means[i % OW >= OW/2] += v / (OW * OH * 1.5);
    }
    fprintf(stderr, "Readback RGB means: %.6f %.6f\n", means[0], means[1]);
    REQUIRE(means[1] > 0.1 && means[1] > means[0] + 0.05);
    // A queued job, one late check, a discarded result and then a fresh
    // result. The full Lite GPU chain must not run on the missed frames.
    test_attach_slots(ctx);
    const unsigned expected_dispatches[] = {1, 0, 1, 3};
    for (unsigned i=0; i<4; ++i) {
        VK(vkResetCommandPool(d.device, pool, 0));
        VK(vkBeginCommandBuffer(cb, &begin));
        if (!i) transition(out, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        frame.flags = WLFSR4_FLAG_COLOR_ONLY | (i ? 0u : WLFSR4_FLAG_RESET);
        ++frame.seq;
        dispatches = 0;
        uint32_t htp = 0;
        rc = wl_fsr412_lite_dispatch(ctx, cb, &frame, color->image, fp16, W,H,
            depth->image, depth->ref.vk_format, motion->image, motion->ref.vk_format,
            VK_NULL_HANDLE, VK_FORMAT_UNDEFINED, out->image, fp16, out->usage, OW,OH,
            PORT_LITE_PREFER_SPATIAL, 0.0f, &used, NULL, &htp, &frames, &why);
        REQUIRE(rc == (i==3 ? 2 : 1) && used == (i==3));
        REQUIRE(htp == (i==3 ? 5600 : 0) && dispatches == expected_dispatches[i]);
        VK(vkEndCommandBuffer(cb));
        VK(vkQueueSubmit(queue, 1, &submit, VK_NULL_HANDLE));
        VK(vkQueueWaitIdle(queue));
        if (i) test_complete_slot(ctx, i);
    }
    port_lite_timing(ctx, 1);
    test_detach_slots(ctx);
    puts("PASS: Vulkan Lite eco prime/busy/discard/fresh, simulated HTP completion, dispatches 1/0/1/3");
    vkUnmapMemory(d.device, host);
    vkDestroyCommandPool(d.device, pool, NULL);
    wl_fsr412_lite_destroy(ctx);
    for (unsigned i=0; i<4; ++i) {
        vkDestroyImageView(d.device, images[i].view, NULL);
        vkDestroyImage(d.device, images[i].image, NULL);
        vkFreeMemory(d.device, images[i].memory, NULL);
    }
    vkDestroyBuffer(d.device, buffer, NULL);
    vkFreeMemory(d.device, host, NULL);
    vkDestroyDevice(d.device, NULL);
    vkDestroyInstance(d.instance, NULL);
    puts("PASS: Lite GPU 1280x720 to 1920x1080 on software Vulkan (no HTP)");
    return 0;
}
