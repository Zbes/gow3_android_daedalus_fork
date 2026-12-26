// SPDX-License-Identifier: GPL-2.0-or-later
// No Android device or player DLL needed. Run under timeout to detect blocking polls.
#include "video_core/renderer_vulkan/lsfg_startup_job.h"
#include <cassert>
#include <latch>
#include <stdexcept>
#include <thread>

struct State {
    unsigned multiplier = 2;
    bool zero_fg = false;
    bool On() const { return multiplier >= 2; }
    bool operator==(const State&) const = default;
};

struct Engine {
    static inline std::atomic<int> providers{};
    unsigned multiplier;
    unsigned width;
    bool local;
    Engine(unsigned m, unsigned w, bool zero = false) : multiplier(m), width(w), local(zero) {
        if (!local) assert(providers.fetch_add(1) == 0);
    }
    ~Engine() {
        if (!local) assert(providers.fetch_sub(1) == 1);
    }
    bool IsZero() const { return local; }
};
using Job = Vulkan::LsfgStartupJob<State, Engine>;
using Result = std::unique_ptr<Engine>;

int main() {
    using namespace std::chrono_literals;
    const auto presenter = std::this_thread::get_id();
    std::latch entered{1}, release{1};
    std::atomic<int> starts{};
    State state;
    Result active;
    unsigned width = 1280;
    {
        Job job;
        auto prepare = [&](State next, unsigned w, unsigned h, const std::atomic<bool>&) -> Result {
            assert(std::this_thread::get_id() != presenter && h == 720);
            const int attempt = ++starts;
            if (attempt == 4) return {};
            if (attempt == 5) throw std::runtime_error("synthetic provider error");
            auto engine = std::make_unique<Engine>(next.multiplier, w);
            if (attempt == 1) {
                entered.count_down();
                // Simulate a provider call that cannot be interrupted.
                release.wait();
            }
            return engine;
        };
        auto poll = [&] { return job.Poll(state, width, 720, active, prepare); };
        auto await_active = [&] {
            while (!active) {
                bool changed = poll();
                assert(changed == static_cast<bool>(active));
                std::this_thread::sleep_for(100us);
            }
        };
        assert(!poll());
        entered.wait();
        for (int i = 0; i < 1000; ++i) assert(!poll() && !active);
        // Changing settings must not destroy a running future or block.
        job.Reset();
        state.multiplier = 0;
        assert(!poll());
        job.Reset();
        state = {2, true};
        active = std::make_unique<Engine>(2, width, true);
        assert(!poll() && active->IsZero());
        active.reset();
        job.Reset();
        state = {3, false};
        assert(!poll() && starts == 1);
        release.count_down();
        await_active();
        assert(starts == 2 && active->multiplier == 3 && active->width == width);
        width = 960;
        assert(poll() && !active);
        await_active();
        assert(starts == 3 && active->width == width);
        active.reset(); // ProcessFrame error: stay off, don't retry every frame.
        for (int i = 0; i < 100; ++i) assert(!poll());
        assert(starts == 3);
        for (int attempt : {4, 5}) {
            job.Reset();
            while (starts < attempt) {
                assert(!poll() && !active);
                std::this_thread::yield();
            }
            for (int i = 0; i < 100; ++i) {
                assert(!poll() && !active);
                std::this_thread::sleep_for(100us);
            }
            assert(starts == attempt);
        }
        job.Reset();
        await_active();
        assert(starts == 6);
        active.reset();
    }
    // Destruction signals cancellation and joins before releasing the device.
    std::latch started{1};
    std::atomic<bool> stopped{};
    {
        Job job;
        assert(!job.Poll(state, width, 720, active,
            [&](State, unsigned, unsigned, const std::atomic<bool>& cancel) -> Result {
                started.count_down();
                while (!cancel.load()) std::this_thread::yield();
                stopped = true;
                return {};
            }));
        started.wait();
    }
    assert(stopped && Engine::providers == 0);
    std::puts("PASS: LSFG nonblocking startup, stale/off/ZeroFG, resize, failures and teardown");
}
