// SPDX-License-Identifier: GPL-3.0-or-later
// Run the actual spatial.comp twice on lavapipe, with a host reference in
// place of HTP. This checks packing, the shared memory layout and unpacking.
// A passing test says nothing about device-specific HTP availability or speed.
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <vulkan/vulkan.h>
#include "port_spatial.h"

#define CHECK(x) do { if (!(x)) { \
    fprintf(stderr, "line %d: %s\n", __LINE__, #x); exit(1); \
} } while (0)
#define VK(call) CHECK((call) == VK_SUCCESS)
enum { IW=1280, IH=720, OW=1920, OH=1080, IN=IW*IH, OUT=OW*OH };
typedef struct { VkBuffer buf; VkDeviceMemory mem; uint8_t *ptr; } Buffer;
typedef struct { VkImage img; VkDeviceMemory mem; VkImageView view; } Image;
static VkInstance instance;
static VkPhysicalDevice physical;
static VkDevice dev;
static VkQueue queue;
static VkCommandPool commands;
static VkCommandBuffer cb;
static VkDescriptorPool pool;
static VkDescriptorSetLayout bindings;
static VkDescriptorSet set;
static VkPipelineLayout layout;
static VkPipeline pipeline;
static VkSampler sampler;
static Buffer staging, tensor;
static Image source, target;
static const VkImageSubresourceRange color = {VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};

static VkDeviceMemory allocate(VkMemoryRequirements req, VkMemoryPropertyFlags flags) {
    VkPhysicalDeviceMemoryProperties props;
    vkGetPhysicalDeviceMemoryProperties(physical, &props);
    uint32_t i;
    for (i = 0; i < props.memoryTypeCount; ++i)
        if ((req.memoryTypeBits & (1u << i)) &&
            (props.memoryTypes[i].propertyFlags & flags) == flags) break;
    CHECK(i < props.memoryTypeCount);
    VkDeviceMemory mem;
    VkMemoryAllocateInfo info = {.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,
        .allocationSize=req.size, .memoryTypeIndex=i};
    VK(vkAllocateMemory(dev, &info, NULL, &mem));
    return mem;
}

static Buffer buffer(VkDeviceSize bytes, VkBufferUsageFlags usage) {
    Buffer b;
    VkBufferCreateInfo ci = {.sType=VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO,
        .size=bytes, .usage=usage};
    VK(vkCreateBuffer(dev, &ci, NULL, &b.buf));
    VkMemoryRequirements req;
    vkGetBufferMemoryRequirements(dev, b.buf, &req);
    b.mem = allocate(req, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    VK(vkBindBufferMemory(dev, b.buf, b.mem, 0));
    void *mapped;
    VK(vkMapMemory(dev, b.mem, 0, VK_WHOLE_SIZE, 0, &mapped));
    b.ptr = mapped;
    return b;
}

static Image image(unsigned w, unsigned h, VkFormat format, VkImageUsageFlags usage) {
    Image im;
    VkImageCreateInfo ci = {.sType=VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO, .imageType=VK_IMAGE_TYPE_2D,
        .format=format, .extent={w,h,1}, .mipLevels=1, .arrayLayers=1,
        .samples=VK_SAMPLE_COUNT_1_BIT, .tiling=VK_IMAGE_TILING_OPTIMAL, .usage=usage};
    VK(vkCreateImage(dev, &ci, NULL, &im.img));
    VkMemoryRequirements req;
    vkGetImageMemoryRequirements(dev, im.img, &req);
    im.mem = allocate(req, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    VK(vkBindImageMemory(dev, im.img, im.mem, 0));
    VkImageViewCreateInfo vi = {.sType=VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO, .image=im.img,
        .viewType=VK_IMAGE_VIEW_TYPE_2D, .format=format, .subresourceRange=color};
    VK(vkCreateImageView(dev, &vi, NULL, &im.view));
    return im;
}

static void start(const char *path) {
    VkApplicationInfo app = {.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO, .apiVersion=VK_API_VERSION_1_1};
    const char *layer = "VK_LAYER_KHRONOS_validation";
    VkInstanceCreateInfo ic = {.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,
        .pApplicationInfo=&app, .enabledLayerCount=1, .ppEnabledLayerNames=&layer};
    VK(vkCreateInstance(&ic, NULL, &instance));
    uint32_t count = 1;
    VK(vkEnumeratePhysicalDevices(instance, &count, &physical));
    CHECK(count == 1);
    VkPhysicalDeviceProperties props;
    vkGetPhysicalDeviceProperties(physical, &props);
    printf("Vulkan: %s\n", props.deviceName);
    CHECK(props.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU);
    VkQueueFamilyProperties family;
    vkGetPhysicalDeviceQueueFamilyProperties(physical, &count, &family);
    CHECK(count == 1 && (family.queueFlags & VK_QUEUE_COMPUTE_BIT));
    const float priority = 1;
    VkDeviceQueueCreateInfo qi = {.sType=VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,
        .queueCount=1, .pQueuePriorities=&priority};
    VkDeviceCreateInfo dc = {.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,
        .queueCreateInfoCount=1, .pQueueCreateInfos=&qi};
    VK(vkCreateDevice(physical, &dc, NULL, &dev));
    vkGetDeviceQueue(dev, 0, 0, &queue);
    VkCommandPoolCreateInfo cp = {.sType=VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,
        .flags=VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT};
    VK(vkCreateCommandPool(dev, &cp, NULL, &commands));
    VkCommandBufferAllocateInfo ca = {.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,
        .commandPool=commands, .level=VK_COMMAND_BUFFER_LEVEL_PRIMARY, .commandBufferCount=1};
    VK(vkAllocateCommandBuffers(dev, &ca, &cb));

    staging = buffer(OUT * 8, VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT);
    tensor = buffer(2 * OUT * 4, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
    source = image(IW, IH, VK_FORMAT_R8G8B8A8_UNORM,
                   VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT);
    target = image(OW, OH, VK_FORMAT_R16G16B16A16_SFLOAT,
                   VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_STORAGE_BIT);
    VkSamplerCreateInfo si = {.sType=VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
    VK(vkCreateSampler(dev, &si, NULL, &sampler));

    const VkDescriptorType types[] = {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER,
        VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER};
    VkDescriptorSetLayoutBinding ports[3];
    VkDescriptorPoolSize sizes[3];
    VkWriteDescriptorSet writes[3];
    for (unsigned i = 0; i < 3; ++i) {
        ports[i] = (VkDescriptorSetLayoutBinding){i,types[i],1,VK_SHADER_STAGE_COMPUTE_BIT,NULL};
        sizes[i] = (VkDescriptorPoolSize){types[i],1};
    }
    VkDescriptorSetLayoutCreateInfo ds = {.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO,
        .bindingCount=3, .pBindings=ports};
    VK(vkCreateDescriptorSetLayout(dev, &ds, NULL, &bindings));
    VkDescriptorPoolCreateInfo dp = {.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO,
        .maxSets=1, .poolSizeCount=3, .pPoolSizes=sizes};
    VK(vkCreateDescriptorPool(dev, &dp, NULL, &pool));
    VkDescriptorSetAllocateInfo da = {.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO,
        .descriptorPool=pool, .descriptorSetCount=1, .pSetLayouts=&bindings};
    VK(vkAllocateDescriptorSets(dev, &da, &set));
    VkDescriptorImageInfo images[] = {{sampler,source.view,VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL},
                                      {VK_NULL_HANDLE,target.view,VK_IMAGE_LAYOUT_GENERAL}};
    VkDescriptorBufferInfo storage = {tensor.buf,0,VK_WHOLE_SIZE};
    for (unsigned i = 0; i < 3; ++i)
        writes[i] = (VkWriteDescriptorSet){.sType=VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET,
            .dstSet=set, .dstBinding=i, .descriptorCount=1, .descriptorType=types[i],
            .pImageInfo=i < 2 ? &images[i] : NULL, .pBufferInfo=i == 2 ? &storage : NULL};
    vkUpdateDescriptorSets(dev, 3, writes, 0, NULL);

    VkPushConstantRange pc = {VK_SHADER_STAGE_COMPUTE_BIT, 0, 12};
    VkPipelineLayoutCreateInfo pl = {.sType=VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO,
        .setLayoutCount=1, .pSetLayouts=&bindings, .pushConstantRangeCount=1, .pPushConstantRanges=&pc};
    VK(vkCreatePipelineLayout(dev, &pl, NULL, &layout));
    FILE *f = fopen(path, "rb");
    CHECK(f && fseek(f, 0, SEEK_END) == 0);
    long len = ftell(f);
    CHECK(len > 0 && len % 4 == 0 && fseek(f, 0, SEEK_SET) == 0);
    uint32_t *code = malloc((size_t)len);
    CHECK(code && fread(code, 1, (size_t)len, f) == (size_t)len);
    fclose(f);
    VkShaderModuleCreateInfo sm = {.sType=VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO,
        .codeSize=(size_t)len, .pCode=code};
    VkShaderModule module;
    VK(vkCreateShaderModule(dev, &sm, NULL, &module));
    free(code);
    VkComputePipelineCreateInfo pi = {.sType=VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO,
        .layout=layout, .stage={.sType=VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO,
            .stage=VK_SHADER_STAGE_COMPUTE_BIT, .module=module, .pName="main"}};
    VK(vkCreateComputePipelines(dev, VK_NULL_HANDLE, 1, &pi, NULL, &pipeline));
    vkDestroyShaderModule(dev, module, NULL);
}

static void transition(VkImage img, VkImageLayout before, VkImageLayout after,
                       VkAccessFlags read, VkAccessFlags write) {
    VkImageMemoryBarrier bar = {.sType=VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER,
        .srcAccessMask=read, .dstAccessMask=write, .oldLayout=before, .newLayout=after,
        .srcQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED, .dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED,
        .image=img, .subresourceRange=color};
    vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,
                         0, 0, NULL, 0, NULL, 1, &bar);
}

// Each invocation starts after queue retirement. Upload a different source for
// unpacking so accidental use of the next frame at the borders is visible.
static void dispatch(unsigned unpack, unsigned decode) {
    VkCommandBufferBeginInfo begin = {.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    VK(vkBeginCommandBuffer(cb, &begin));
    transition(source.img, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
               0, VK_ACCESS_TRANSFER_WRITE_BIT);
    VkBufferImageCopy copy = {.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1},
                              .imageExtent={IW,IH,1}};
    vkCmdCopyBufferToImage(cb, staging.buf, source.img, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
    transition(source.img, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
               VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT);
    transition(target.img, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL,
               0, VK_ACCESS_SHADER_WRITE_BIT);
    vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
    vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_COMPUTE, layout, 0, 1, &set, 0, NULL);
    const uint32_t pc[] = {unpack, decode, OUT};
    vkCmdPushConstants(cb, layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof pc, pc);
    vkCmdDispatch(cb, unpack ? 240 : 160, unpack ? 135 : 90, 1);
    if (unpack) {
        transition(target.img, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                   VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT);
        copy.imageExtent = (VkExtent3D){OW,OH,1};
        vkCmdCopyImageToBuffer(cb, target.img, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                               staging.buf, 1, &copy);
    }
    VkMemoryBarrier host = {.sType=VK_STRUCTURE_TYPE_MEMORY_BARRIER,
        .srcAccessMask=VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT,
        .dstAccessMask=VK_ACCESS_HOST_READ_BIT};
    vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_HOST_BIT,
                         0, 1, &host, 0, NULL, 0, NULL);
    VK(vkEndCommandBuffer(cb));
    VkSubmitInfo submit = {.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO,
        .commandBufferCount=1, .pCommandBuffers=&cb};
    VK(vkQueueSubmit(queue, 1, &submit, VK_NULL_HANDLE));
    VK(vkQueueWaitIdle(queue));
}

static void check_pack(unsigned decode) {
    memset(tensor.ptr, 0xcd, 2 * OUT * 4);
    for (int y = 0; y < IH; ++y) {
        for (int x = 0; x < IW; ++x) {
            uint8_t *p = staging.ptr + 4 * (y * IW + x);
            p[0] = 13*x + 7*y;
            p[1] = x ^ (43*y);
            p[2] = (x / 5 + y / 7) % 2 ? 251 : 4;
            p[3] = x + y; // tensor alpha must be 255 even for transparent source pixels
        }
    }
    dispatch(0, decode);
    int expected[256];
    for (int i = 0; i < 256; ++i) {
        double c = i / 255.0;
        if (decode) c = c < 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4);
        expected[i] = (int)(sqrt(c) * 255 + 0.5);
    }
    for (int i = 0; i < 4 * IN; ++i) {
        int ref = i % 4 == 3 ? 255 : expected[staging.ptr[i]];
        if (tensor.ptr[i] != ref) {
            fprintf(stderr, "pack decode=%u byte=%d source=%u got=%u expected=%d\n",
                    decode, i, staging.ptr[i], tensor.ptr[i], ref);
            exit(1);
        }
    }
    for (int i = 4 * IN; i < 8 * OUT; ++i) CHECK(tensor.ptr[i] == 0xcd);
}

static int clamp(int v, int high) {
    return v < 0 ? 0 : (v > high ? high : v);
}

// CPU surrogate for the one quantized convolution. Feed real filters into
// DCR tiles, keeping a second, row-major reference for shader readback.
static uint8_t expected[OUT][3];
static void convolve(void) {
    size_t bytes;
    const uint8_t *pack = port_spatial_wpack(&bytes);
    CHECK(bytes == 6664);
    const uint8_t *weights = pack + 1336;
    uint8_t *tiles = tensor.ptr + 4 * OUT;
    memset(tiles, 0x37, OUT * 4); // poison all edge tiles
    for (int by = 1; by < 359; ++by) {
        for (int bx = 1; bx < 639; ++bx) {
            for (int phase = 0; phase < 9; ++phase) {
                int sum[3] = {0};
                for (int k = 0; k < 36; ++k) {
                    const uint8_t *src = tensor.ptr + 4 * ((2*by+k/6-2)*IW + 2*bx+k%6-2);
                    for (int c = 0; c < 3; ++c) {
                        int coeff = weights[(k*4+c)*36 + 4*phase+c] - 128;
                        sum[c] += coeff * src[c];
                    }
                }
                int pos = (3*by + phase/3)*OW + 3*bx + phase%3;
                uint8_t *tile = tiles + 4 * ((by*640 + bx)*9 + phase);
                for (int c = 0; c < 3; ++c)
                    expected[pos][c] = tile[c] = clamp((sum[c] + 72) / 144, 255);
                tile[3] = 255;
            }
        }
    }
}

// Boundary reconstruction uses the paired input, not padded HTP data.
// Evaluate at exact sample centers with double precision.
static double edge(int x, int y, int c) {
    double sx = (x+0.5)/1.5 - 0.5, sy = (y+0.5)/1.5 - 0.5;
    int ix = (int)floor(sx), iy = (int)floor(sy);
    double tx = sx-ix, ty = sy-iy, value = 0;
    for (int j = 0; j < 2; ++j)
        for (int i = 0; i < 2; ++i) {
            int p = clamp(iy+j,IH-1)*IW + clamp(ix+i,IW-1);
            value += (i ? tx : 1-tx) * (j ? ty : 1-ty) * tensor.ptr[4*p+c];
        }
    return value;
}

static void check_unpack(unsigned decode) {
    memset(staging.ptr, 0, OUT*8);
    dispatch(1, decode);
    double max_error = 0;
    for (int y = 0; y < OH; ++y) {
        for (int x = 0; x < OW; ++x) {
            int p = y*OW + x;
            int border = x < 3 || x >= OW-3 || y < 3 || y >= OH-3;
            _Float16 rgba[4];
            memcpy(rgba, staging.ptr + p*8, sizeof rgba);
            CHECK(rgba[3] == 1);
            for (int c = 0; c < 3; ++c) {
                double v = (border ? edge(x,y,c) : expected[p][c]) / 255.0;
                double error = fabs((double)rgba[c] - v*v);
                // One FP16 ulp plus coordinate roundoff in the bilinear border.
                if (!(error <= (border ? 0.0010 : 0.00050))) {
                    fprintf(stderr, "unpack decode=%u x=%d y=%d c=%d got=%g expected=%g\n",
                            decode, x, y, c, (double)rgba[c], v*v);
                    exit(1);
                }
                if (error > max_error) max_error = error;
            }
        }
    }
    printf("PASS: decode=%u, %d packed and %d unpacked pixels, max error %.7g\n",
           decode, IN, OUT, max_error);
}

static void stop(void) {
    vkDestroyCommandPool(dev, commands, NULL);
    vkDestroyPipeline(dev, pipeline, NULL);
    vkDestroyPipelineLayout(dev, layout, NULL);
    vkDestroyDescriptorPool(dev, pool, NULL);
    vkDestroyDescriptorSetLayout(dev, bindings, NULL);
    vkDestroySampler(dev, sampler, NULL);
    Image images[] = {source, target};
    Buffer buffers[] = {staging, tensor};
    for (int i = 0; i < 2; ++i) {
        vkDestroyImageView(dev, images[i].view, NULL);
        vkDestroyImage(dev, images[i].img, NULL);
        vkFreeMemory(dev, images[i].mem, NULL);
        vkUnmapMemory(dev, buffers[i].mem);
        vkDestroyBuffer(dev, buffers[i].buf, NULL);
        vkFreeMemory(dev, buffers[i].mem, NULL);
    }
    vkDestroyDevice(dev, NULL);
    vkDestroyInstance(instance, NULL);
}

int main(int argc, char **argv) {
    CHECK(argc == 2);
    start(argv[1]);
    for (unsigned decode = 0; decode < 2; ++decode) {
        check_pack(decode);
        convolve();
        check_unpack(decode);
    }
    stop();
    return 0;
}
