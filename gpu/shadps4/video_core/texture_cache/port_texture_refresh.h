// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once

namespace VideoCore::PortTexture {
// The region walker has already established byte overlap. Never replace an
// authoritative render target or an alias with partially updated buffer data.
constexpr bool RefreshOverlap(bool sync2, bool single_sample, bool depth, bool target,
                              bool gpu_modified, bool aliased) {
    return sync2 && single_sample && !depth && !target && !gpu_modified && !aliased;
}
// UpdateSize lays out all layers of level n before level n+1. Two views
// with the same base address may therefore use unrelated bytes at every
// smaller mip. Use separate cached images when both can be reloaded.
template <class Info>
constexpr bool SeparateMipLayouts(const Info& a, const Info& b, bool sync2,
                                  bool sampled_2d, bool target, bool modified, bool aliased) {
    return sampled_2d && a.props.is_block && b.props.is_block &&
           a.resources.layers != b.resources.layers &&
           a.resources.levels > 1 && b.resources.levels > 1 &&
           RefreshOverlap(sync2, a.num_samples == 1 && b.num_samples == 1,
                          a.props.is_depth || b.props.is_depth, target, modified, aliased) &&
           a.mips_layout[1].offset != b.mips_layout[1].offset;
}
constexpr bool CanSkipByCpuHash(bool sync2, bool gpu_dirty) {
    return !sync2 || !gpu_dirty;
}
} // namespace VideoCore::PortTexture
