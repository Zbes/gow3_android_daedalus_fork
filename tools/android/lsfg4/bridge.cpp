// SPDX-License-Identifier: GPL-3.0-or-later
// Experimental LSFG 4 provider for the existing Bionic frame generator ABI.
// Only the game presenter's two AHB images are used. No screen capture.
#include <volk.h>
#include <android/hardware_buffer.h>
#include <sys/stat.h>
#include <unistd.h>
#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>
#include "gow3_lsfg_api.h"
#include "android_shader_loader.hpp"
#include "lsfg4/lsfg_4_0.hpp"

namespace LSFG_4_0 { bool port_frame_done(uint64_t) noexcept; }
PFN_vkGetInstanceProcAddr port_dispatch=nullptr;

namespace {
std::mutex guard;
struct Model {
    std::string cache;
    float flow=0.5f;
    int context=-1, count=0, format=0;
    uint64_t device=0;
    bool ready=false, half=false, in_flight=false;
} model;
int generation=0;
int message(char *out, size_t n, const char *text, int result=-1) {
    if(out && n) std::snprintf(out,n,"%s",text);
    return result;
}
void finish() {
    if(model.context>=0) LSFG_4_0::finalize();
    model.context=-1;
    model.in_flight=false;
}
// Match both IDs before sharing images. Never select a different Vulkan driver.
uint64_t match_gpu(const Gow3LsfgConfig &c, bool &half) {
    volkInitializeCustom(port_dispatch);
    if(!vkCreateInstance) throw std::runtime_error("Missing Vulkan loader");
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.apiVersion=VK_API_VERSION_1_3;
    VkInstanceCreateInfo info{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    info.pApplicationInfo=&app;
    VkInstance vk{};
    if(vkCreateInstance(&info,nullptr,&vk)!=VK_SUCCESS) throw std::runtime_error("Cannot create Vulkan instance");
    volkLoadInstance(vk);
    struct Scope { VkInstance handle; ~Scope(){vkDestroyInstance(handle,nullptr);} } release{vk};
    uint32_t n=0;
    if(vkEnumeratePhysicalDevices(vk,&n,nullptr)!=VK_SUCCESS || !n) throw std::runtime_error("No Vulkan device");
    std::vector<VkPhysicalDevice> devices(n);
    if(vkEnumeratePhysicalDevices(vk,&n,devices.data())!=VK_SUCCESS) throw std::runtime_error("Cannot enumerate GPUs");
    for(uint32_t i=0;i<n;i++) {
        VkPhysicalDeviceIDProperties ids{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ID_PROPERTIES};
        VkPhysicalDeviceProperties2 props{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2,&ids};
        vkGetPhysicalDeviceProperties2(devices[i],&props);
        if(std::memcmp(ids.deviceUUID,c.device_uuid,16) || std::memcmp(ids.driverUUID,c.driver_uuid,16)) continue;
        if(props.properties.apiVersion<VK_API_VERSION_1_2) throw std::runtime_error("LSFG 4 requires Vulkan 1.2");
        VkPhysicalDeviceShaderFloat16Int8Features fp{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_FLOAT16_INT8_FEATURES};
        VkPhysicalDeviceFeatures2 features{VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2,&fp};
        vkGetPhysicalDeviceFeatures2(devices[i],&features);
        half=c.fp16 && fp.shaderFloat16;
        return (uint64_t(props.properties.vendorID)<<32)|props.properties.deviceID;
    }
    throw std::runtime_error("LSFG 4 GPU and driver do not match the game");
}
void prepare(const std::string &dll) {
    using namespace lsfg_android;
    struct stat st{};
    if(stat(dll.c_str(),&st)!=0 || !S_ISREG(st.st_mode) || st.st_size<=0)
        throw std::runtime_error("Import your own Lossless.dll first");
    model.cache=dll+".port-lsfg4";
    if(mkdir(model.cache.c_str(),0700)!=0 && errno!=EEXIST) throw std::runtime_error("No private cache");
    const auto tag=std::string("ac113a0-")+std::to_string(st.st_ino)+"-"+std::to_string(st.st_size)+"-"+
        std::to_string(st.st_mtim.tv_sec)+"-"+std::to_string(st.st_mtim.tv_nsec);
    const auto file=model.cache+"/version";
    std::string previous;
    {std::ifstream in(file); in>>previous;}
    if(previous!=tag || !lsfg40_shaders_available(model.cache)) {
        unlink(file.c_str());
        if(extract_dll_to_spirv(dll,model.cache)!=kOk || !lsfg40_shaders_available(model.cache))
            throw std::runtime_error("LSFG 4 unavailable. Import a current Steam Lossless Scaling DLL or choose 3.1");
        std::ofstream out(file); out<<tag;
    }
    model.half=model.half && lsfg40_shaders_available(model.cache,true);
}
}
#define PORT_API extern "C" GOW3_LSFG_API
PORT_API int bb_lsfg_init(const Gow3LsfgConfig *c,Gow3LsfgInfo *info,char *err,size_t len) {
    std::lock_guard lock(guard);
    if(!c || !info || !c->dll_path || !c->vk_get_instance_proc_addr || model.ready || c->hdr ||
       c->generation_count<1 || c->generation_count>3 || !std::isfinite(c->flow_scale) ||
       (c->shared_format!=37 && c->shared_format!=97)) return message(err,len,"Unsupported LSFG 4 setup");
    try {
        model={};
        port_dispatch=reinterpret_cast<PFN_vkGetInstanceProcAddr>(c->vk_get_instance_proc_addr);
        model.device=match_gpu(*c,model.half);
        prepare(c->dll_path);
        model.count=c->generation_count;
        model.format=c->shared_format;
        model.flow=std::clamp(c->flow_scale,0.25f,1.f);
        *info={};
        info->input_ahb_usage=info->output_ahb_usage=AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE |
            AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;
        // Request the host's fence path. No ownership is transferred until completion.
        info->sync_fd_ok=0;
        model.ready=true;
        return 0;
    } catch(const std::exception &e) { return message(err,len,e.what()); }
}
PORT_API int bb_lsfg_create_context(AHardwareBuffer *a,AHardwareBuffer *b,AHardwareBuffer *const *outputs,
    uint32_t count,uint32_t w,uint32_t h,int32_t format,char *err,size_t len) {
    std::lock_guard lock(guard);
    if(!model.ready || !a || !b || !outputs || count!=model.count || !w || !h || format!=model.format)
        return message(err,len,"Invalid LSFG 4 buffers");
    for(unsigned i=0;i<count;i++) if(!outputs[i]) return message(err,len,"Missing LSFG 4 output");
    try {
        finish();
        LSFG_4_0::initialize(model.device,false,model.flow,[](const std::string &name) {
            using namespace lsfg_android;
            return load_cached_spirv(model.cache,std::stoul(name),model.half?ShaderCache::Lsfg40Fp16:ShaderCache::Lsfg40);
        },a,b,{outputs,outputs+count},VkExtent2D{w,h},VkFormat(format));
        model.context=++generation;
        return model.context;
    } catch(const std::exception &e) {
        LSFG_4_0::finalize();
        return message(err,len,e.what());
    }
}
PORT_API int bb_lsfg_present(int id,int fd,uint32_t count,Gow3LsfgPresent *out,char *err,size_t len) {
    std::lock_guard lock(guard);
    if(fd>=0) {close(fd);return message(err,len,"Expected a completed input fence");}
    if(!out || id<0 || id!=model.context || count>model.count) return message(err,len,"Invalid LSFG 4 frame");
    *out={{-1,-1,-1},-1,0};
    try {
        std::vector<float> positions;
        for(uint32_t i=0;i<count;i++) positions.push_back(float(i+1)/(count+1));
        LSFG_4_0::present(positions);
        model.in_flight=true;
        return 0;
    } catch(const std::exception &e) {return message(err,len,e.what());}
}
PORT_API int bb_lsfg_wait(int id,uint64_t ns) {
    std::lock_guard lock(guard);
    if(id<0 || id!=model.context) return -1;
    if(!model.in_flight) return 0;
    if(!LSFG_4_0::port_frame_done(ns)) return -1;
    model.in_flight=false;
    return 0;
}
PORT_API void bb_lsfg_destroy_context(int id) {
    std::lock_guard lock(guard);
    if(id>=0 && id==model.context) finish();
}
PORT_API void bb_lsfg_shutdown() {
    std::lock_guard lock(guard);
    finish();
    model={};
    port_dispatch=nullptr;
}
PORT_API int bb_lsfg_shader_set(char *reason,size_t n) {
    std::lock_guard lock(guard);
    return message(reason,n,model.half?"LSFG 4 DXBC to FP16":"LSFG 4 DXBC to FP32",
        !model.ready?-1:(model.half?GOW3_LSFG_SET_FP16_SPIRV:GOW3_LSFG_SET_FP32_DXBC));
}
PORT_API int bb_lsfg_diagnostics(char *buf,size_t len) {
    return message(buf,len,"LSFG 4 (ac113a0), private Vulkan loader, AHB, host fence",0);
}
