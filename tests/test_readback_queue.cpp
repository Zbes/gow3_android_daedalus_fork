#include <cstdint>
#include <cassert>
#include <vector>
#include "video_core/texture_cache/readback_queue.h"
#include "video_core/texture_cache/port_texture_refresh.h"

int main() {
    VideoCore::ReadbackQueue<int> queue;
    std::vector<int> published;
    auto complete = [&](auto& entry) {
        if (entry.valid) published.push_back(entry.payload);
    };
    queue.Push(0x1000, 4096, 3, 1);
    queue.Push(0x1000, 4096, 4, 2);
    assert(queue.RequiredTick(0x1fff, 8) == 4);
    assert(queue.RequiredTick(0x2000, 8) == 0);
    queue.Retire([](auto tick) { return tick <= 2; }, complete);
    assert(published.empty());
    queue.Retire([](auto tick) { return tick <= 3; }, complete);
    assert((published == std::vector<int>{1}));
    unsigned canceled = 0;
    queue.Cancel(0x1001, 1, [&](auto&) { ++canceled; });
    queue.Cancel(0x1001, 1, [&](auto&) { ++canceled; });
    assert(canceled == 1);
    queue.Push(0x1000, 4096, 5, 3);
    queue.Retire([](auto) { return true; }, complete);
    assert((published == std::vector<int>{1, 3}));
    assert(queue.Bytes() == 0);
    assert(!queue.CanFit(65ull << 20));
    for (int i = 0; i < 64; ++i) queue.Push(0x1000, 1, 6, i);
    assert(!queue.CanFit(1));
    assert(queue.RequiredTick(0x1ff0, 1) == 6);
    assert(queue.RequiredTick(0x3000, 1) == 0);
    queue.Retire([](auto) { return true; }, [](auto&) {});
    queue.Push(0x1000, 64ull << 20, 7, 4);
    assert(!queue.CanFit(1));
    assert(queue.RequiredTick(0x1000, 0) == 0);
    queue.Retire([](auto) { return true; }, [](auto&) {});
    assert(queue.CanFit(64ull << 20));

    // Byte rule: a CPU write next to a small pending copy, on the same page but outside its
    // bytes, releases that copy's page protection instead of waiting for the GPU.
    std::vector<std::uint64_t> released;
    auto release = [&](auto& entry) { released.push_back(entry.address); };
    queue.Push(0x10000c00, 4, 8, 5);            // 1x1 image
    queue.Push(0x10001000, 4096, 9, 6);         // a page fully covered by a copy
    queue.Push(0x20000000, 1u << 20, 10, 7);    // large copy
    assert(queue.ReleaseOutside(0x10000100, 8, 64 << 10, release) == 1);
    assert((released == std::vector<std::uint64_t>{0x10000c00}));
    assert(queue.RequiredTick(0x10000100, 8) == 0);   // nothing left to wait for there
    assert(queue.RequiredTick(0x10000c00, 4) == 0);   // neighboring writes no longer block
    assert(queue.RequiredTick(0x10000c00, 4, true) == 8);
    assert(queue.RequiredTick(0x10000100, 8, true) == 0);
    assert(queue.ReleaseOutside(0x10001010, 8, 64 << 10, release) == 0);  // inside the bytes
    assert(queue.RequiredTick(0x10001010, 8) == 9);
    assert(queue.ReleaseOutside(0x20000008, 8, 64 << 10, release) == 0);  // too large
    assert(queue.RequiredTick(0x20000008, 8) == 10);
    unsigned watched = 0, published_released = 0;
    queue.Retire([](auto) { return true; }, [&](auto& entry) {
        watched += entry.watched;
        published_released += entry.valid && !entry.watched;  // still published, no watcher left
    });
    assert(watched == 2 && published_released == 1);

    // Exact overlap: an image upload or free next to a pending copy, on a shared page but not
    // its bytes, neither waits for nor cancels it.
    queue.Push(0x30000c00, 256, 11, 8);         // 8x8 image at the end of a page
    assert(queue.RequiredTick(0x30000000, 0xc00) == 11);
    assert(queue.RequiredTick(0x30000000, 0xc00, true) == 0);
    assert(queue.RequiredTick(0x30000000, 0xc01, true) == 11);
    canceled = 0;
    queue.Cancel(0x30000000, 0xc00, [&](auto&) { ++canceled; }, true);
    assert(canceled == 0);
    published.clear();
    queue.Retire([](auto) { return true; }, complete);
    assert((published == std::vector<int>{8}));

    // A same-page CPU write outside the exposure image temporarily drops the
    // pending copy's watcher. Reusing the original GPU image does not cancel
    // the CPU publication, and must restore its independent write protection.
    using VideoCore::ReadbackWriter;
    constexpr ReadbackWriter owner{41, 77};
    constexpr std::uint64_t addr = 0x40000c00;
    std::uint64_t cpu_hash = 42;
    unsigned rewatched = 0;
    auto verify = [&] { return VideoCore::PortTexture::Unchanged(42, cpu_hash); };
    auto restore = [&](auto address, auto size) {
        assert(address == addr && size == 128);
        ++rewatched;
    };
    auto retain = [&](ReadbackWriter who) {
        return queue.RetainSource(addr, 512, 128, who, verify, restore);
    };
    assert(!retain(owner));
    queue.Push(addr, 128, 12, 9, owner);
    assert(queue.ReleaseOutside(addr - 16, 8, 65536, release) == 1);
    assert(queue.RequiredTick(addr, 4) == 0 && queue.RequiredTick(addr, 4, true) == 12);
    assert(!retain({0, 77}) && !retain({41, 0}));
    assert(!retain({42, 77}) && !retain({41, 78}));
    assert(!queue.RetainSource(addr, 512, 64, owner, verify, restore));
    assert(!queue.RetainSource(addr, 64, 128, owner, verify, restore));
    assert(!queue.RetainSource(addr + 4, 512, 128, owner, verify, restore));
    cpu_hash = 43;  // CPU edits outside the first texel still invalidate the source.
    assert(!retain(owner));
    cpu_hash = 0;   // No reliable snapshot.
    assert(!retain(owner));
    assert(rewatched == 0);
    cpu_hash = 42;
    assert(retain(owner) && retain(owner));
    assert(rewatched == 1 && queue.RequiredTick(addr, 4) == 12);
    assert(queue.ReleaseOutside(addr + 4, 8, 65536, release) == 0);
    assert(queue.Bytes() == 128);
    published.clear();
    queue.Retire([](auto tick) { return tick < 12; }, complete);
    assert(published.empty());
    queue.Retire([](auto tick) { return tick == 12; }, complete);
    assert((published == std::vector<int>{9}));
    assert(!retain(owner) && queue.Bytes() == 0);

    // Foreign writes, including ones in the padded part of the guest image,
    // and ambiguous duplicates always require normal ordered resolution.
    queue.Push(addr, 128, 13, 10, owner);
    queue.Push(addr + 128, 4, 14, 11, {99, 21});
    assert(!retain(owner));
    assert(queue.RequiredTick(addr, 512, true) == 14);
    queue.Cancel(addr + 128, 4, [](auto&) {}, true);
    queue.Push(addr + 512, 4, 15, 12); // same page but outside the allocation
    assert(retain(owner) && queue.RequiredTick(addr, 512, true) == 13);
    queue.Push(addr, 128, 16, 13, owner);
    assert(!retain(owner) && queue.RequiredTick(addr, 512, true) == 16);
    queue.Cancel(addr, 128, [](auto&) {}, true);
    assert(!retain(owner));
    published.clear();
    queue.Retire([](auto) { return true; }, complete);
    assert((published == std::vector<int>{12}));
    assert(queue.Bytes() == 0);

    // Consecutive writes to the same exposure texel may still be queued.
    // Newer GPU contents can be sampled while all CPU publications survive.
    VideoCore::ReadbackReuseStats stats;
    constexpr ReadbackWriter latest{41, 79};
    const auto exposure = [&] {
        return queue.RetainSource(addr, 512, 128, latest, verify, restore, true, &stats);
    };
    queue.Push(addr, 128, 17, 14, owner);
    queue.Push(addr, 128, 18, 15, {41, 78});
    queue.Push(addr, 128, 19, 16, latest);
    assert(!retain(latest)); // Other images must keep the strict single-copy rule.
    assert(queue.ReleaseOutside(addr - 16, 8, 65536, release) == 3);
    rewatched = 0;
    cpu_hash = 43;
    assert(!exposure() && stats.changed == 1 && rewatched == 0);
    cpu_hash = 42;
    assert(exposure() && exposure());
    assert(stats.ordered == 2 && rewatched == 1);
    assert(queue.RequiredTick(addr, 4) == 19 && queue.Bytes() == 384);
    published.clear();
    queue.Retire([](auto tick) { return tick <= 18; }, complete);
    assert((published == std::vector<int>{14, 15}));
    assert(queue.RequiredTick(addr, 4) == 19 && queue.Bytes() == 128);
    queue.Retire([](auto) { return true; }, complete);
    assert((published == std::vector<int>{14, 15, 16}));

    // No rewatch or early retirement on ambiguous ownership or partial overlap.
    const auto reject = [&](ReadbackWriter older, std::uint64_t first_tick,
                            std::uint64_t offset, std::uint64_t bytes) {
        queue.Push(addr + offset, bytes, first_tick, 17, older);
        queue.Push(addr, 128, 22, 18, latest);
        const auto before = stats.conflicts;
        assert(!exposure() && stats.conflicts == before + 1);
        assert(queue.Bytes() == bytes + 128);
        queue.Retire([](auto) { return true; }, [](auto&) {});
    };
    reject({42, 77}, 21, 0, 128); // Different image at the same address.
    reject({41, 0}, 21, 0, 128);
    reject(latest, 21, 0, 128);
    reject({41, 80}, 21, 0, 128);
    reject(owner, 22, 0, 128);
    reject(owner, 0, 0, 128);
    reject(owner, 21, 0, 64);
    reject(owner, 21, 128, 4); // Allocation padding.
    queue.Push(addr, 128, 23, 19, owner);
    queue.Push(addr, 128, 24, 20, {41, 78});
    assert(!exposure()); // The requested latest generation must be present.
    queue.Retire([](auto) { return true; }, [](auto&) {});
    assert(rewatched == 1 && stats.ordered == 2 && queue.Bytes() == 0);

    using VideoCore::PackedLinear8x8;
    static_assert(PackedLinear8x8(8,8,8,256,false,true,true));
    static_assert(!PackedLinear8x8(8,8,8,256,true,true,true));
    static_assert(!PackedLinear8x8(8,8,8,256,false,false,true));
    static_assert(!PackedLinear8x8(8,8,8,256,false,true,false));
    static_assert(!PackedLinear8x8(8,8,16,512,false,true,true));
    static_assert(!PackedLinear8x8(8,8,8,512,false,true,true));
    static_assert(!PackedLinear8x8(4,8,8,256,false,true,true));
    published.clear();
    queue.Push(addr,256,25,21,{41,78});
    queue.Push(addr+256,256,25,22,{42,73});
    queue.Push(addr,256,26,23,latest);
    assert(!queue.RetainSource(addr,256,256,latest,verify,restore));
    assert(queue.RetainSource(addr,256,256,latest,verify,restore,true));
    assert(!queue.RetainSource(addr,256,256,latest,[]{return false;},restore,true));
    assert(!queue.RetainSource(addr,256,256,ReadbackWriter{42,79},verify,restore,true));
    int checks=0;
    queue.Retire([&](auto tick) { ++checks; return tick <= 25; },complete);
    assert(checks == 2 && queue.Bytes() == 256);
    assert((published == std::vector<int>{21,22}));
    assert(queue.RequiredTick(addr,256,true) == 26);
    queue.Retire([](auto tick){return tick == 26;},complete);
    assert((published == std::vector<int>{21,22,23}) && queue.Bytes() == 0);
}
