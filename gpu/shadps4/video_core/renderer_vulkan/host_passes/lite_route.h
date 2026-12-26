// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <chrono>
#include <cstring>
#include <cstdio>

namespace Vulkan::HostPasses {
// Owned by the draw thread. GPU pipeline creation and HTP readiness are
// independent. Keep an HTP error latched until this presenter is recreated.
struct LiteRoute {
    char reason[112]{};
    unsigned missed{};
    bool prefer_spatial{};
    using Clock = std::chrono::steady_clock;
    using Time = Clock::time_point;
    Time retry_at{};
    unsigned cooldown_seconds{3}, attempts{}, hits{}, stable{};
    bool cooling{}, probing{};

    bool GpuOnly() const { return cooling || reason[0] != 0; }
    const char* Reason() const { return cooling ? "no_timely_htp_results" : reason; }
    bool UseSpatial() const { return prefer_spatial && GpuOnly(); }
    bool CanReleaseUnused(bool recorded, unsigned long long dispatched) const {
        return UseSpatial() && !cooling && !recorded && dispatched == 0;
    }

    void Fallback(const char* why) {
        if (reason[0]) return;
        cooling = probing = false;
        std::snprintf(reason, sizeof(reason), "%s", why && *why ? why : "htp_unavailable");
        std::fprintf(stderr, "PORT_LITE_FALLBACK %s %s\n", prefer_spatial ? "sgsr1" : "gpu", reason);
    }
    bool WaitForGraph(const char* status) {
        if (GpuOnly()) return false;
        // The worker may have finished between the two readiness queries.
        if (status && (!std::strcmp(status, "compiling") || !std::strcmp(status, "ready")))
            return true;
        Fallback(status);
        return false;
    }
    // The presenter queries this before transitioning the source for a
    // compute read. Do not mutate history until Render sees an eligible frame.
    bool Bypass(Time now) const {
        return UseSpatial() && (!cooling || now < retry_at);
    }
    bool Bypass() const { return !cooling ? UseSpatial() : Bypass(Clock::now()); }

    bool BeginProbe(Time now) {
        if (!cooling || now < retry_at || reason[0]) return false;
        cooling = false;
        probing = true;
        attempts = hits = missed = stable = 0;
        std::fprintf(stderr, "PORT_SR retry no_timely_htp_results\n");
        return true;
    }
    void Rest(Time now) {
        cooling = true;
        probing = false;
        retry_at = now + std::chrono::seconds(cooldown_seconds);
        std::fprintf(stderr, "PORT_SR cooldown no_timely_htp_results seconds=%u fallback=%s\n",
                     cooldown_seconds, prefer_spatial ? "sgsr1" : "gpu");
        cooldown_seconds = cooldown_seconds >= 15 ? 30 : cooldown_seconds * 2;
    }
    void ResetHistory() { missed = 0; }
    void Presented(bool used_htp, Time now = Clock::now()) {
        if (GpuOnly()) return;
        if (probing) {
            ++attempts;
            if (used_htp) ++hits;
            if (hits >= 3) {
                probing = false;
                missed = 0;
                std::fprintf(stderr, "PORT_SR recovered hits=%u frames=%u\n", hits, attempts);
            } else if (attempts >= 12) {
                Rest(now);
            }
            return;
        }
        if (used_htp) {
            missed = 0;
            if (cooldown_seconds > 3 && ++stable >= 60) cooldown_seconds = 3;
        } else if (++missed >= 120) {
            Rest(now);
        }
    }
};
} // namespace Vulkan::HostPasses
