// SPDX-License-Identifier: GPL-3.0-or-later
// Exercise the compute reference and fused presentation shader on lavapipe.
// CPU convolution stands in for HTP and supplies the same tensor to both paths.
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
static VkRenderPass pass;
static VkFramebuffer framebuffer;
static VkPipeline pp_pipeline;
static VkPipelineLayout pp_layout;
static VkDescriptorSetLayout pp_bindings;
static VkDescriptorSet pp_set;
typedef struct { float gamma; uint32_t hdr, srgb_input, width, height; } Settings;
_Static_assert(sizeof(Settings) == 20, "postprocessing push constants");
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

static VkShaderModule shader(const char *path) {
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
    return module;
}

// Reuse the FP16 readback target so the fragment comparison is independent
// of the device's display format, alpha conversion and scanout.
static void start_pp(const char *vertex, const char *fragment) {
    VkDescriptorSetLayoutBinding input = {1,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,
                                          VK_SHADER_STAGE_FRAGMENT_BIT,NULL};
    VkDescriptorSetLayoutCreateInfo ds = {.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO,
        .bindingCount=1, .pBindings=&input};
    VK(vkCreateDescriptorSetLayout(dev, &ds, NULL, &pp_bindings));
    VkDescriptorSetAllocateInfo da = {.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO,
        .descriptorPool=pool, .descriptorSetCount=1, .pSetLayouts=&pp_bindings};
    VK(vkAllocateDescriptorSets(dev, &da, &pp_set));
    VkDescriptorBufferInfo data = {tensor.buf,0,VK_WHOLE_SIZE};
    VkWriteDescriptorSet write = {.sType=VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET,
        .dstSet=pp_set, .dstBinding=1, .descriptorCount=1,
        .descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, .pBufferInfo=&data};
    vkUpdateDescriptorSets(dev, 1, &write, 0, NULL);

    VkPushConstantRange pc = {VK_SHADER_STAGE_FRAGMENT_BIT,0,sizeof(Settings)};
    VkPipelineLayoutCreateInfo pl = {.sType=VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO,
        .setLayoutCount=1, .pSetLayouts=&pp_bindings, .pushConstantRangeCount=1, .pPushConstantRanges=&pc};
    VK(vkCreatePipelineLayout(dev, &pl, NULL, &pp_layout));

    VkAttachmentDescription attachment = {.format=VK_FORMAT_R16G16B16A16_SFLOAT,
        .samples=VK_SAMPLE_COUNT_1_BIT, .loadOp=VK_ATTACHMENT_LOAD_OP_CLEAR,
        .storeOp=VK_ATTACHMENT_STORE_OP_STORE, .stencilLoadOp=VK_ATTACHMENT_LOAD_OP_DONT_CARE,
        .stencilStoreOp=VK_ATTACHMENT_STORE_OP_DONT_CARE,
        .initialLayout=VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
        .finalLayout=VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
    VkAttachmentReference ref = {0,VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
    VkSubpassDescription sub = {.pipelineBindPoint=VK_PIPELINE_BIND_POINT_GRAPHICS,
        .colorAttachmentCount=1, .pColorAttachments=&ref};
    VkRenderPassCreateInfo rp = {.sType=VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO,
        .attachmentCount=1, .pAttachments=&attachment, .subpassCount=1, .pSubpasses=&sub};
    VK(vkCreateRenderPass(dev, &rp, NULL, &pass));
    VkFramebufferCreateInfo fb = {.sType=VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO,
        .renderPass=pass, .attachmentCount=1, .pAttachments=&target.view, .width=OW, .height=OH, .layers=1};
    VK(vkCreateFramebuffer(dev, &fb, NULL, &framebuffer));

    VkPipelineShaderStageCreateInfo stages[2] = {
        {.sType=VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO,
         .stage=VK_SHADER_STAGE_VERTEX_BIT, .module=shader(vertex), .pName="main"},
        {.sType=VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO,
         .stage=VK_SHADER_STAGE_FRAGMENT_BIT, .module=shader(fragment), .pName="main"}
    };
    VkPipelineVertexInputStateCreateInfo vi = {
        .sType=VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
    VkPipelineInputAssemblyStateCreateInfo ia = {
        .sType=VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO,
        .topology=VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST};
    VkViewport viewport = {0,0,OW,OH,0,1};
    VkRect2D area = {{0,0},{OW,OH}};
    VkPipelineViewportStateCreateInfo vp = {.sType=VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO,
        .viewportCount=1, .pViewports=&viewport, .scissorCount=1, .pScissors=&area};
    VkPipelineRasterizationStateCreateInfo rs = {
        .sType=VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO,
        .polygonMode=VK_POLYGON_MODE_FILL, .cullMode=VK_CULL_MODE_NONE, .lineWidth=1.0f};
    VkPipelineMultisampleStateCreateInfo ms = {
        .sType=VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO,
        .rasterizationSamples=VK_SAMPLE_COUNT_1_BIT};
    VkPipelineColorBlendAttachmentState rgba = {.colorWriteMask=0xf};
    VkPipelineColorBlendStateCreateInfo blend = {
        .sType=VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO,
        .attachmentCount=1, .pAttachments=&rgba};
    VkGraphicsPipelineCreateInfo gp = {.sType=VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO,
        .stageCount=2, .pStages=stages, .pVertexInputState=&vi, .pInputAssemblyState=&ia,
        .pViewportState=&vp, .pRasterizationState=&rs, .pMultisampleState=&ms,
        .pColorBlendState=&blend, .layout=pp_layout, .renderPass=pass};
    VK(vkCreateGraphicsPipelines(dev, VK_NULL_HANDLE, 1, &gp, NULL, &pp_pipeline));
    for (int i = 0; i < 2; ++i) vkDestroyShaderModule(dev, stages[i].module, NULL);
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
    CHECK(count == 1 && (family.queueFlags & VK_QUEUE_COMPUTE_BIT) &&
          (family.queueFlags & VK_QUEUE_GRAPHICS_BIT));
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
                   VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_STORAGE_BIT |
                   VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT);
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
    sizes[2].descriptorCount = 2;
    VkDescriptorPoolCreateInfo dp = {.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO,
        .maxSets=2, .poolSizeCount=3, .pPoolSizes=sizes};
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
    VkShaderModule module = shader(path);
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

static void finish(void) {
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
    finish();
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

// The new route directly reads the preceding tensor in post_process.frag.
// Keep the reference independent of the compute shader's FP16 store.
static double display_value(double code, double gamma) {
    const double linear = (code / 255.0) * (code / 255.0);
    return linear < 0.0031308 ? 12.92 * linear / gamma
                               : 1.055 * pow(linear, 1.0 / (3.4 - gamma)) - 0.055;
}

static void check_pp(unsigned decode, float gamma) {
    VkCommandBufferBeginInfo begin = {.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    VK(vkBeginCommandBuffer(cb, &begin));
    transition(target.img, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
               0, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
    VkClearValue clear = {.color={.float32={0,0,0,0}}};
    VkRenderPassBeginInfo draw = {.sType=VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO,
        .renderPass=pass, .framebuffer=framebuffer, .renderArea={{0,0},{OW,OH}},
        .clearValueCount=1, .pClearValues=&clear};
    vkCmdBeginRenderPass(cb, &draw, VK_SUBPASS_CONTENTS_INLINE);
    vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, pp_pipeline);
    vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, pp_layout, 0, 1, &pp_set, 0, NULL);
    const Settings pc = {gamma,0,0,OW,OH};
    vkCmdPushConstants(cb, pp_layout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof pc, &pc);
    vkCmdDraw(cb, 3, 1, 0, 0);
    vkCmdEndRenderPass(cb);
    transition(target.img, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
               VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT);
    VkBufferImageCopy copy = {.imageSubresource={VK_IMAGE_ASPECT_COLOR_BIT,0,0,1},
                              .imageExtent={OW,OH,1}};
    vkCmdCopyImageToBuffer(cb, target.img, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, staging.buf, 1, &copy);
    finish();

    double lut[256], max_error = 0;
    for (int i = 0; i < 256; ++i) lut[i] = display_value(i, gamma);
    // Non-symmetric source tiles and poisoned outer tiles expose reversed
    // axes, a wrong DCR swizzle, and accidental use of zero-padded samples.
    for (int y = 0; y < OH; ++y) {
        for (int x = 0; x < OW; ++x) {
            int p = y*OW + x;
            int border = x < 3 || x >= OW-3 || y < 3 || y >= OH-3;
            _Float16 rgba[4];
            memcpy(rgba, staging.ptr + p*8, sizeof rgba);
            CHECK(rgba[3] == 1);
            for (int c = 0; c < 3; ++c) {
                double ref = border ? display_value(edge(x,y,c), gamma) : lut[expected[p][c]];
                double error = fabs((double)rgba[c] - ref);
                // One FP16 ulp, plus FP32 bilinear coordinate error at the border.
                if (!(error <= (border ? 0.0010 : 0.00051))) {
                    fprintf(stderr, "fused decode=%u gamma=%g x=%d y=%d c=%d got=%g expected=%g\n",
                            decode, gamma, x, y, c, (double)rgba[c], ref);
                    exit(1);
                }
                if (error > max_error) max_error = error;
            }
        }
    }
    printf("PASS: fused NPU15 decode=%u gamma=%g pixels=%d max error %.7g\n",
           decode, gamma, OUT, max_error);
}

static void stop(void) {
    vkDestroyCommandPool(dev, commands, NULL);
    vkDestroyPipeline(dev, pp_pipeline, NULL);
    vkDestroyPipelineLayout(dev, pp_layout, NULL);
    vkDestroyFramebuffer(dev, framebuffer, NULL);
    vkDestroyRenderPass(dev, pass, NULL);
    vkDestroyPipeline(dev, pipeline, NULL);
    vkDestroyPipelineLayout(dev, layout, NULL);
    vkDestroyDescriptorPool(dev, pool, NULL);
    vkDestroyDescriptorSetLayout(dev, bindings, NULL);
    vkDestroyDescriptorSetLayout(dev, pp_bindings, NULL);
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
    CHECK(argc == 4);
    start(argv[1]);
    start_pp(argv[2], argv[3]);
    for (unsigned decode = 0; decode < 2; ++decode) {
        check_pack(decode);
        convolve();
        check_unpack(decode);
        check_pp(decode, 1.0f);
        check_pp(decode, 1.125f);
    }
    stop();
    return 0;
}
