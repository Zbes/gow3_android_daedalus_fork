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
// Never overwrite an upload with an unmodified CPU copy. Multisampled
// images cannot be uploaded, so their only source is the GPU.
constexpr bool PreserveGpu(bool safe_to_download, unsigned samples) {
    return safe_to_download || samples > 1;
}
constexpr bool NeedBaseline(bool gpu_dirty, bool gpu_modified, bool writable, unsigned bytes) {
    return !gpu_dirty && (gpu_modified || writable || bytes <= 65536);
}
constexpr bool Unchanged(unsigned long long before, unsigned long long now) {
    return before != 0 && before == now;
}
constexpr bool CanSkipByCpuHash(bool sync2, bool gpu_dirty) {
    return !sync2 || !gpu_dirty;
}
constexpr int SliceIndex(unsigned long long relative, unsigned mip_offset, unsigned mip_size,
                         unsigned layers, unsigned child_size, unsigned child_layers) {
    if (!layers || !child_layers || child_layers > layers || !mip_size || mip_size % layers ||
        relative < mip_offset) return -1;
    const unsigned stride = mip_size / layers;
    const auto delta = relative - mip_offset;
    if (delta >= mip_size || delta % stride || child_size != stride * child_layers ||
        child_size > mip_size - delta) return -1;
    return int(delta / stride);
}

// Resolve against the final parent. Later candidates may have replaced
// the original parent, or overlapped its bytes without changing the view.
template<class Info>
bool ResolveView(const Info& child, const Info& parent, int& mip, int& slice) {
    mip = slice = -1;
    if (child.guest_address == parent.guest_address) return true;
    const int m = child.MipOf(parent);
    if (m < 0) return false;
    const int s = child.SliceOf(parent, m);
    if (s < 0) return false;
    mip = m;
    slice = s;
    return true;
}
template<class Base>
constexpr Base ViewBase(Base guest, int mip, int slice) {
    if (mip > 0) guest.level += unsigned(mip);
    if (slice > 0) guest.layer += unsigned(slice);
    return guest;
}
} // namespace VideoCore::PortTexture
