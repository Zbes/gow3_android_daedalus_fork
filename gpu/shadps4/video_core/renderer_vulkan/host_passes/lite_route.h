// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <cstring>
#include <cstdio>

namespace Vulkan::HostPasses {
// Owned by the draw thread. GPU pipeline creation and HTP readiness are
// independent. Keep an HTP error latched until this presenter is recreated.
struct LiteRoute {
    char reason[112]{};
    unsigned missed{};
    bool prefer_spatial{};
    bool GpuOnly() const { return reason[0] != 0; }
    bool UseSpatial() const { return prefer_spatial && GpuOnly(); }
    bool CanReleaseUnused(bool recorded, unsigned long long dispatched) const {
        return UseSpatial() && !recorded && dispatched == 0;
    }

    void Fallback(const char* why) {
        if (GpuOnly()) return;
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
    void ResetHistory() { missed = 0; }
    void Presented(bool used_htp) {
        if (GpuOnly()) return;
        if (used_htp) missed = 0;
        else if (++missed >= 120) Fallback("no_timely_htp_results");
    }
};
} // namespace Vulkan::HostPasses
