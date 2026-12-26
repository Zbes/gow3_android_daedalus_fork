// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once

#include <chrono>

namespace Vulkan {

// Android 12+ can advance the FIFO on SurfaceControl commit. Use it to
// separate each generated/real pair without putting the game thread to sleep.
// The app reports the *active* refresh, never the list of supported modes.
class LsfgPairPacing {
public:
    using Clock = std::chrono::steady_clock;
    using Time = Clock::time_point;

    void Configure(unsigned multiplier, bool pace) {
        *this = {};
        paired = multiplier == 2 && pace;
    }

    bool PollDue(Time now) {
        if (!paired || now < next_poll) return false;
        next_poll = now + std::chrono::milliseconds(250);
        return true;
    }

    void Display(unsigned refresh) {
        eligible = refresh >= 120 && refresh <= 1000;
        if (!eligible) slow = 0;
    }

    bool Ordered(Time now) const {
        return paired && eligible && now >= resume;
    }

    // A 60 Hz compositor can still be imposed by system power policy. Avoid
    // letting a stale display hint halve game FPS. Never recycle a buffer
    // ourselves; the app retains ownership until its normal RELEASE.
    bool BackOff(Time start, Time now) {
        if (!Ordered(now)) return false;
        const auto waited = now - start;
        if (waited < std::chrono::milliseconds(12)) {
            if (slow) --slow;
            return false;
        }
        if (waited < std::chrono::milliseconds(40) && ++slow < 3) return false;
        slow = 0;
        resume = now + std::chrono::seconds(5);
        return true;
    }

private:
    bool paired{};
    bool eligible{};
    unsigned slow{};
    Time next_poll{};
    Time resume{};
};

} // namespace Vulkan
