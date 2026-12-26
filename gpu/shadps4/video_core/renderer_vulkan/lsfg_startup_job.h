// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once

#include <atomic>
#include <chrono>
#include <cstdio>
#include <exception>
#include <future>
#include <memory>
#include <utility>

namespace Vulkan {

// Single presenter, single LSFG provider. The provider has process-global state:
// never start a second build before the old result has been retired. Only the
// presenter polls the future and owns active. The worker sees immutable request
// copies plus a cancellation flag, never any game frames or queue submissions.
template<class State, class Engine>
class LsfgStartupJob {
public:
    ~LsfgStartupJob() {
        Reset();
        // This object must die before the game VkDevice referenced by the worker.
        // A cancelled engine with no submissions owns no scheduler resources.
        if (work.valid()) work.wait();
    }

    void Reset() {
        cancel.store(true);
        attempted = false;
    }

    template<class Prepare>
    bool Poll(const State& requested, unsigned width, unsigned height,
              std::unique_ptr<Engine>& active, Prepare prepare) {
        const Request current{requested, width, height};
        bool changed = false;
        if (active && !active->IsZero() && width && height && !(current == building)) {
            // A resize also requires a new set of shared AHB images.
            active.reset();
            Reset();
            changed = true;
        }
        const bool wanted = !active && requested.On() && !requested.zero_fg && width && height;
        if (work.valid()) {
            if (!wanted || !(current == building)) Reset();
            if (work.wait_for(std::chrono::seconds(0)) != std::future_status::ready)
                return changed;
            try {
                auto result = work.get();
                if (!cancel.load()) {
                    active = std::move(result);
                    return active != nullptr;
                }
                // Destroy stale contexts here, before starting the next provider.
            } catch (const std::exception& error) {
                std::fprintf(stderr, "LSFG startup failed: %s\n", error.what());
            } catch (...) {
                std::fprintf(stderr, "LSFG startup failed\n");
            }
        }
        if (!wanted || attempted) return changed;
        // Latch failures, including ProcessFrame disabling the active engine.
        // Only an explicit settings write (Reset) requests another attempt.
        attempted = true;
        building = current;
        cancel.store(false);
        try {
            work = std::async(std::launch::async, [this, current, prepare = std::move(prepare)] {
                return prepare(current.state, current.width, current.height, std::as_const(cancel));
            });
        } catch (const std::exception& error) {
            std::fprintf(stderr, "LSFG worker unavailable: %s\n", error.what());
        }
        return changed;
    }

private:
    struct Request {
        State state{};
        unsigned width{}, height{};
        bool operator==(const Request&) const = default;
    };
    Request building{};
    bool attempted{};
    std::atomic<bool> cancel{};
    std::future<std::unique_ptr<Engine>> work;
};

} // namespace Vulkan
