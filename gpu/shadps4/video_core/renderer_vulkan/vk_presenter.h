// SPDX-FileCopyrightText: Copyright 2024 shadPS4 Emulator Project
// SPDX-License-Identifier: GPL-2.0-or-later

#pragma once

#include <deque>
#include <atomic>
#include <chrono>

#include <condition_variable>

#include "core/libraries/videoout/buffer.h"
#include "video_core/renderer_vulkan/host_passes/fsr_pass.h"
#include "video_core/renderer_vulkan/host_passes/pp_pass.h"
#include "video_core/renderer_vulkan/host_passes/lite_pass.h"
#include "video_core/renderer_vulkan/vk_instance.h"
#include "video_core/renderer_vulkan/vk_runtime.h"
#include "video_core/renderer_vulkan/vk_scheduler.h"
#include "video_core/renderer_vulkan/vk_swapchain.h"
#ifdef __ANDROID__
#include "gow3_lsfg_state.h"
#include "gow3_lsfg.h"
#endif
#include "video_core/texture_cache/texture_cache.h"

namespace Frontend {
class WindowSDL;
}

namespace AmdGpu {
struct Liverpool;
}

namespace Vulkan {

struct Frame {
    u32 width;
    u32 height;
    VmaAllocation allocation;
    vk::Image image;
    vk::ImageView image_view;
    vk::Fence present_done;
    vk::Semaphore ready_semaphore;
    u64 ready_tick;
    bool is_hdr{false};
    u8 id{};
#ifdef __ANDROID__
    vk::Extent2D fg_extent{};
    Frame* fg_input{};
#endif

};

enum SchedulerType {
    Draw,
    Present,
    CpuFlip,
};

class Rasterizer;
#ifdef __ANDROID__
class Lsfg;
#endif

class Presenter {
public:
    Presenter(Frontend::WindowSDL& window, AmdGpu::Liverpool* liverpool);
    ~Presenter();

    HostPasses::PostProcessingPass::Settings& GetPPSettingsRef() {
        return pp_settings;
    }

    HostPasses::FsrPass::Settings& GetFsrSettingsRef() {
        return fsr_settings;
    }

    Frontend::WindowSDL& GetWindow() const {
        return window;
    }

    Rasterizer& GetRasterizer() const {
        return *rasterizer.get();
    }

    bool IsHDRSupported() const {
        return swapchain.HasHDR();
    }

    void SetHDR(bool enable) {
        if (!IsHDRSupported()) {
            return;
        }
        swapchain.SetHDR(enable);
        pp_settings.hdr = enable ? 1 : 0;
    }

    VideoCore::Image& RegisterVideoOutSurface(
        const Libraries::VideoOut::BufferAttributeGroup& attribute, VAddr cpu_address) {
        vo_buffers_addr.emplace_back(cpu_address);
        auto desc = VideoCore::TextureCache::ImageDesc{attribute, cpu_address};
        const auto image_id = texture_cache.FindImage(desc);
        auto& image = texture_cache.GetImage(image_id);
        image.usage.vo_surface = 1u;
        return image;
    }

    bool IsVideoOutSurface(const AmdGpu::ColorBuffer& color_buffer) const;

    Frame* PrepareFrame(const Libraries::VideoOut::BufferAttributeGroup& attribute,
                        VAddr cpu_address);

    Frame* PrepareBlankFrame(bool present_thread);

    void Present(Frame* frame, bool is_reusing_frame = false, bool is_game_frame = true);
    /// gow3: a black frame with the loading screen (Gow3Overlay::SetLoading) only.
    void PresentLoadingFrame();
    Frame* PrepareLastFrame();

private:
    Frame* GetRenderFrame();

    bool RecreateFrame(Frame* frame, u32 width, u32 height, bool optional = false);

#ifdef __ANDROID__
    void PollLsfgState();
    void ApplyLsfgState(const Gow3LsfgState::State& next);
    void ApplyLsfgOutputMode();
    void ApplyFramesCap();
    bool PresentWithLsfg(Frame* frame, Frame& input);
    void ScaleGenerated(vk::CommandBuffer cmd, vk::Image generated, Frame& scratch,
                        vk::Extent2D extent);
    void WriteLsfgStats();
#endif
    void SetExpectedGameSize(s32 width, s32 height);

private:
    float expected_ratio{1920.0 / 1080.0f};
    u32 expected_frame_width{1920};
    u32 expected_frame_height{1080};

    Frontend::WindowSDL& window;
    Instance instance;
    HostPasses::FsrPass fsr_pass;
    HostPasses::FsrPass::Settings fsr_settings{};
    HostPasses::PostProcessingPass::Settings pp_settings{};
    HostPasses::PostProcessingPass pp_pass;
#if defined(__ANDROID__) && defined(GOW3_PORT_LITE) && GOW3_PORT_LITE
    std::unique_ptr<HostPasses::LitePass> lite_pass;
#endif
    AmdGpu::Liverpool* liverpool;
    Scheduler draw_scheduler;
    std::deque<u64> recent_frame_ticks; ///< gow3: GOW3_FRAMES_AHEAD bound (PrepareFrame)
    Scheduler present_scheduler;
    Scheduler flip_scheduler;
#ifdef __ANDROID__
    Gow3LsfgState::State lsfg_requested{Gow3LsfgState::Initial()};
    Gow3LsfgState::Watcher lsfg_watch{lsfg_requested};
    std::unique_ptr<Lsfg> lsfg;
    LsfgStartup lsfg_startup;
    // Native inputs are owned by their presentation slots, never by the guest.
    std::vector<Frame> fg_inputs;
    std::atomic_bool need_fg_input{false};
    bool fg_memory_fallback{}; // draw thread
    vk::Extent2D last_fg_input{}; // presentation thread
    std::atomic<u32> frames_cap{0};
    std::chrono::steady_clock::time_point lsfg_stats_ts{};
    bool lsfg_stats_active{false};
    bool lsfg_stats_cleared{false};
    bool reset_fg_history{true};
    u32 fg_generation{};
#endif
    Swapchain swapchain;
    Runtime runtime;
    std::unique_ptr<Rasterizer> rasterizer;
    VideoCore::TextureCache& texture_cache;
    vk::UniqueCommandPool command_pool;
    std::vector<Frame> present_frames;
    std::queue<Frame*> free_queue;
    Frame* last_submit_frame;
    std::mutex free_mutex;
    std::condition_variable free_cv;
    std::condition_variable_any frame_cv;
    std::vector<VAddr> vo_buffers_addr;
};

} // namespace Vulkan
