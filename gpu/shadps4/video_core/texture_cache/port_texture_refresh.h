// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once

namespace VideoCore::PortTexture {
// The region walker has already established byte overlap. Never replace an
// authoritative render target or an alias with partially updated buffer data.
constexpr bool RefreshOverlap(bool sync2, bool single_sample, bool depth, bool target,
                              bool gpu_modified, bool aliased) {
    return sync2 && single_sample && !depth && !target && !gpu_modified && !aliased;
}
constexpr bool CanSkipByCpuHash(bool sync2, bool gpu_dirty) {
    return !sync2 || !gpu_dirty;
}
} // namespace VideoCore::PortTexture
