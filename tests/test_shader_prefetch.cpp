// SPDX-License-Identifier: GPL-2.0-or-later
#include "video_core/renderer_vulkan/vk_shader_prefetch.h"

#include <atomic>
#include <cassert>
#include <cstdio>
#include <thread>
using namespace Vulkan::ShaderPrefetch;
struct MockStage { std::size_t perm_idx; };

int main() {
    std::vector<std::uint8_t> meta(120, 0xcd);
    std::vector<std::uint32_t> binary{0x07230203, 0x00010000, 1, 2, 0, 0x10000};
    Seal seal{};
    assert(!Inspect(meta, seal)); // legacy entries are pipeline-only
    Finish(meta, 0x1234, Digest(binary));
    assert(Inspect(meta, seal) && seal.program == 0x1234);
    assert(Valid(binary, seal.binary));
    binary[5] ^= 0x10;
    assert(!Valid(binary, seal.binary)); // replaced SPIR-V, stale metadata
    assert(!Valid({}, seal.binary));
    binary[0] = 0;
    assert(!Valid(binary, Digest(binary)));
    auto truncated = meta;
    truncated.pop_back();
    assert(!Inspect(truncated, seal));
    meta[20] ^= 1;
    assert(!Inspect(meta, seal));
    assert(!Inspect({}, seal));
    std::vector<std::uint8_t> huge(MaxMeta, 1);
    Finish(huge, 42, 22);
    assert(!Inspect(huge, seal));

    Ready<MockStage> index;
    auto stage = [](std::size_t i) { return std::make_shared<MockStage>(MockStage{i}); };
    assert(index.Take(99).empty());
    assert(!index.Offer(1, stage(MaxIndex), 4));
    assert(!index.Offer(1, stage(2), MaxBytes+1));
    assert(index.Offer(2, stage(5), 32));
    assert(index.Offer(2, stage(0), 64));
    auto batch = index.Take(2);
    assert(batch.size() == 2 && batch[0]->perm_idx == 5 && batch[1]->perm_idx == 0);
    assert(index.Take(2).empty());
    assert(index.Offer(3, stage(1), MaxBytes-96));
    assert(!index.Offer(4, stage(0), 1));
    index.Clear();
    assert(index.Take(3).empty());

    Ready<MockStage> concurrent;
    std::atomic<bool> done{};
    std::thread reader([&] {
        for (unsigned i = 0; i != MaxSlots; ++i)
            assert(concurrent.Offer(i, stage(i % MaxIndex), 4096));
        assert(!concurrent.Offer(100000, stage(0), 1));
        done = true;
    });
    std::vector<bool> seen(MaxSlots);
    auto poll = [&] {
        for (unsigned i=0; i<MaxSlots; ++i) {
            auto item = concurrent.Take(i);
            if (item.empty()) continue;
            assert(!seen[i] && item.size() == 1 && item[0]->perm_idx == i % MaxIndex);
            seen[i] = true;
        }
    };
    while (!done.load()) poll();
    reader.join();
    poll();
    for (bool result : seen) assert(result);
    std::puts("PASS: sealed shader pairs, stale and truncated records, bounded prefetch and concurrent adoption");
}
