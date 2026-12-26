#pragma once

#include <cstdint>
#include <cassert>
#include <deque>
#include <utility>

namespace VideoCore {

// Identify a specific GPU write even if a cache slot or guest address is reused.
// Zero is reserved for callers that cannot establish the writer.
struct ReadbackWriter {
    std::uint64_t uid{}, generation{};
};

// Copies retire in submission order, including overlapping guest ranges.
template <typename Payload>
class ReadbackQueue {
public:
    struct Entry {
        std::uint64_t address, size, tick;
        Payload payload;
        bool valid = true;
        bool watched = true; ///< still protects its pages (see ReleaseOutside)
        ReadbackWriter writer{};
    };
    bool CanFit(std::uint64_t size) const {
        return entries.size() < 64 && size <= MaxBytes && bytes <= MaxBytes - size;
    }
    void Push(std::uint64_t address, std::uint64_t size, std::uint64_t tick, Payload payload,
              ReadbackWriter writer = {}) {
        assert(CanFit(size));
        entries.push_back({address, size, tick, std::move(payload), true, true, writer});
        bytes += size;
    }
    /// `exact`: only copies sharing bytes with the range, not just a page (spartanport: for consumers
    /// that read or drop exactly those bytes, e.g. an image upload).
    std::uint64_t RequiredTick(std::uint64_t address, std::uint64_t size, bool exact = false) const {
        // The last match already has the required submission tick.
        for (auto it = entries.rbegin(); it != entries.rend(); ++it) {
            const auto& entry = *it;
            // SpartanPort #1325. Releasing a shared page cannot release a dependency on the bytes.
            if (entry.valid && (exact || entry.watched) && Overlaps(entry, address, size, exact)) {
                return entry.tick;
            }
        }
        return 0;
    }

    // Retain the source image of a pending GPU -> RAM copy only if it is still the
    // sole writer of these texels. Guest allocations may have trailing padding.
    // Check overlaps against the full allocation, then verify CPU bytes under the
    // caller's image and queue locks. Publication and staging lifetime are unchanged.
    template <class Unchanged, class Rewatch>
    bool RetainSource(std::uint64_t address, std::uint64_t size, std::uint64_t copy_size,
                      ReadbackWriter writer, Unchanged unchanged, Rewatch rewatch) {
        if (!writer.uid || !writer.generation || !copy_size || copy_size > size) return false;
        Entry* own = nullptr;
        for (auto& entry : entries) {
            if (!entry.valid || !Overlaps(entry, address, size, true)) continue;
            if (own || entry.address != address || entry.size != copy_size ||
                entry.writer.uid != writer.uid || entry.writer.generation != writer.generation)
                return false;
            own = &entry;
        }
        if (!own || !unchanged()) return false;
        // A neighbouring write can have released the copy's page watcher.
        // Restore its own protection before returning to the game; a later
        // CPU write into these bytes must still drain the copy first.
        if (!own->watched) {
            rewatch(own->address, own->size);
            own->watched = true;
        }
        return true;
    }
    template <typename Callback>
    void Cancel(std::uint64_t address, std::uint64_t size, Callback&& cancel, bool exact = false) {
        for (auto& entry : entries) {
            if (entry.valid && Overlaps(entry, address, size, exact)) {
                cancel(entry);
                entry.valid = false;
            }
        }
    }
    /// gow3: a CPU access to [address, address + size) that shares pages with small copies but
    /// not their bytes stops waiting for them: each such copy is unwatched (`release` drops its
    /// page protection) and still published when the GPU is done. Returns the copies released.
    template <typename Release>
    unsigned ReleaseOutside(std::uint64_t address, std::uint64_t size, std::uint64_t max_size,
                            Release&& release) {
        unsigned released = 0;
        for (auto& entry : entries) {
            if (entry.valid && entry.watched && entry.size <= max_size &&
                OverlapsPage(entry, address, size) &&
                !(address < entry.address + entry.size && entry.address < address + size)) {
                release(entry);
                entry.watched = false;
                ++released;
            }
        }
        return released;
    }
    template <typename Ready, typename Complete>
    void Retire(Ready&& ready, Complete&& complete) {
        while (!entries.empty() && ready(entries.front().tick)) {
            complete(entries.front());
            bytes -= entries.front().size;
            entries.pop_front();
        }
    }
    std::uint64_t Bytes() const { return bytes; }

private:
    static bool OverlapsPage(const Entry& entry, std::uint64_t address, std::uint64_t size) {
        if (!size) return false;
        const auto begin = entry.address & ~std::uint64_t{4095};
        const auto end = (entry.address + entry.size + 4095) & ~std::uint64_t{4095};
        return address < end && begin < address + size;
    }
    static bool Overlaps(const Entry& entry, std::uint64_t address, std::uint64_t size, bool exact) {
        if (!exact) return OverlapsPage(entry, address, size);
        return size && address < entry.address + entry.size && entry.address < address + size;
    }
    static constexpr std::uint64_t MaxBytes = 64ull << 20;
    std::deque<Entry> entries;
    std::uint64_t bytes = 0;
};
} // namespace VideoCore
