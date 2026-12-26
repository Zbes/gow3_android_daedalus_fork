// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once

#include <algorithm>
#include <array>
#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <span>
#include <unordered_map>
#include <vector>
#include "driver_cache_file.h"

namespace Vulkan::ShaderPrefetch {
// Keep the existing serialized prefix. Only new records with a matching pair
// checksum may be reused independently of the pipeline that created them.
using Bytes = std::span<const std::uint8_t>;
using Words = std::span<const std::uint32_t>;
using U64 = std::uint64_t;
constexpr U64 Tag = 0x3145504150533347ull;
constexpr std::size_t MaxMeta = 256u << 10;
constexpr std::size_t MaxBinary = 1u << 20;
constexpr std::size_t MaxIndex = 64;
constexpr std::size_t MaxSlots = 1024;
constexpr std::size_t MaxBytes = 16u << 20;
struct Seal {
    U64 tag, program, binary, meta;
};
static_assert(sizeof(Seal) == 32);
inline U64 Digest(Words spv) {
    return DriverCacheFile::Checksum(
        {reinterpret_cast<const std::uint8_t*>(spv.data()), spv.size_bytes()});
}
inline void Finish(std::vector<std::uint8_t>& data, U64 program, U64 digest) {
    Seal seal{Tag, program, digest, DriverCacheFile::Checksum(data)};
    const auto pos = data.size();
    data.resize(pos + sizeof(seal));
    std::memcpy(data.data()+pos, &seal, sizeof(seal));
}
inline bool Inspect(Bytes data, Seal& seal) {
    if (data.size() < sizeof(Seal)+24 || data.size() > MaxMeta) return false;
    std::memcpy(&seal, data.data()+data.size()-sizeof(seal), sizeof(seal));
    return seal.tag == Tag && seal.program &&
           seal.meta == DriverCacheFile::Checksum(data.first(data.size()-sizeof(seal)));
}
inline bool Valid(Words code, U64 digest) {
    return code.size() > 5 && code.size_bytes() <= MaxBinary && code[0] == 0x07230203 &&
           code[3] && !code[4] && Digest(code) == digest;
}

// A short-lived second index into the background reader's modules. Publication
// never requires taking the program-cache lock on the I/O thread. The GPU only
// tries this on a miss and can always use its normal compilation path instead.
template<class Stage> class Ready {
public:
    using List = std::vector<std::shared_ptr<Stage>>;
    bool Offer(U64 hash, std::shared_ptr<Stage> stage, std::size_t cost) {
        std::scoped_lock lock{mutex};
        if (offered >= MaxSlots || cost > MaxBytes - bytes || stage->perm_idx >= MaxIndex)
            return false;
        auto& group = ready[hash];
        if (group.size() >= MaxIndex) return false;
        group.emplace_back(std::move(stage));
        ++offered;
        bytes += cost;
        return true;
    }
    void Clear() {
        std::scoped_lock lock{mutex};
        ready.clear();
    }
    List Take(U64 hash) {
        std::unique_lock lock{mutex, std::try_to_lock};
        if (!lock) return {};
        auto entry = ready.extract(hash);
        if (!entry) return {};
        return std::move(entry.mapped());
    }
    // Reader-only accounting, monotonic across Take to bound work per start.
    std::size_t offered{}, bytes{};
private:
    std::mutex mutex;
    std::unordered_map<U64,List> ready;
};
} // namespace Vulkan::ShaderPrefetch
