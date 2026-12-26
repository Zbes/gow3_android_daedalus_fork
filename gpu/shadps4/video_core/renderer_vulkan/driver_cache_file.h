// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include <array>
#include <atomic>
#include <optional>
#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <span>
#include <vector>

namespace Vulkan::DriverCacheFile {
constexpr std::size_t MaxBytes = 128u << 20;
struct Identity {
    std::uint32_t vendor{}, device{}, driver{};
    std::array<std::uint8_t, 16> uuid{};
};
inline std::uint64_t Checksum(std::span<const std::uint8_t> data) {
    std::uint64_t hash = 14695981039346656037ull;
    for (auto byte : data) { hash ^= byte; hash *= 1099511628211ull; }
    return hash;
}
inline bool ValidPayload(std::span<const std::uint8_t> data, const Identity& id) {
    if (data.size() < 32 || data.size() > MaxBytes) return false;
    std::array<std::uint32_t, 4> header{};
    std::memcpy(header.data(), data.data(), 16);
    return header[0] >= 32 && header[0] <= data.size() && header[1] == 1 &&
           header[2] == id.vendor && header[3] == id.device &&
           std::memcmp(data.data() + 16, id.uuid.data(), 16) == 0;
}
// GDC1 on-disk format. The header and driver bytes are independent writes.
// Do not allocate or checksum a second full-sized cache at each checkpoint.
using Header = std::array<std::uint8_t, 48>;
inline Header MakeHeader(std::size_t length, const Identity& id, std::uint64_t hash) {
    Header header{};
    const std::array<std::uint32_t, 4> fields{0x31434447, id.vendor, id.device, id.driver};
    const std::uint64_t size = length;
    std::memcpy(header.data(), fields.data(), 16);
    std::memcpy(header.data() + 16, id.uuid.data(), 16);
    std::memcpy(header.data() + 32, &size, 8);
    std::memcpy(header.data() + 40, &hash, 8);
    return header;
}
inline bool Matches(const Header& header, std::span<const std::uint8_t> data, const Identity& id) {
    if (!ValidPayload(data, id)) return false;
    std::uint64_t hash{};
    std::memcpy(&hash, header.data() + 40, 8);
    return header == MakeHeader(data.size(), id, hash) && hash == Checksum(data);
}
inline std::vector<std::uint8_t> Encode(std::span<const std::uint8_t> data, const Identity& id) {
    if (!ValidPayload(data, id)) return {};
    auto header = MakeHeader(data.size(), id, Checksum(data));
    std::vector<std::uint8_t> out(header.size() + data.size());
    std::memcpy(out.data(), header.data(), header.size());
    std::memcpy(out.data() + header.size(), data.data(), data.size());
    return out;
}
inline std::vector<std::uint8_t> Decode(std::span<const std::uint8_t> file, const Identity& id) {
    Header header{};
    if (file.size() < header.size() + 32 || file.size() > MaxBytes + header.size()) return {};
    std::memcpy(header.data(), file.data(), header.size());
    const auto data = file.subspan(header.size());
    if (!Matches(header, data, id)) return {};
    return {data.begin(), data.end()};
}
inline std::vector<std::uint8_t> Load(const std::filesystem::path& path, const Identity& id) {
    std::ifstream file(path, std::ios::binary | std::ios::ate);
    if (!file) return {};
    Header header{};
    const std::streamoff size = file.tellg();
    if (size < std::streamoff(header.size() + 32) || size > std::streamoff(MaxBytes + header.size())) return {};
    file.seekg(0);
    if (!file.read(reinterpret_cast<char*>(header.data()), header.size())) return {};
    std::vector<std::uint8_t> data(static_cast<std::size_t>(size) - header.size());
    if (!file.read(reinterpret_cast<char*>(data.data()), std::streamsize(data.size())) ||
        !Matches(header, data, id)) return {};
    return data;
}
enum class SaveResult { Failed, Unchanged, Written };

// Only Changed() runs on compiler threads. Begin and Finish are serialized
// by the checkpoint mutex. A compile racing with a snapshot must remain
// visible to the NEXT checkpoint, even if this snapshot reaches disk later.
class SlotRevision {
public:
    void Changed() noexcept { revision.fetch_add(1, std::memory_order_release); }

    std::optional<std::uint64_t> Begin(bool periodic, std::size_t slot) noexcept {
        const auto observed = revision.load(std::memory_order_acquire);
        // Slot zero also receives background warm-up and synchronous work.
        if (periodic && slot != 0 && saved && *saved == observed) return std::nullopt;
        saved.reset(); // Any failed query, short read or exception must retry.
        return observed;
    }

    void Finish(std::uint64_t observed, SaveResult result) noexcept {
        if (result != SaveResult::Failed) saved = observed;
    }

private:
    std::atomic<std::uint64_t> revision{0};
    std::optional<std::uint64_t> saved;
};

inline SaveResult Checkpoint(const std::filesystem::path& path, std::span<const std::uint8_t> data,
                 const Identity& id, std::uint64_t* saved_hash) {
    if (!ValidPayload(data, id)) return SaveResult::Failed;
    const auto hash = Checksum(data);
    if (saved_hash && *saved_hash == hash) return SaveResult::Unchanged;
    const auto header = MakeHeader(data.size(), id, hash);
    std::error_code error;
    if (path.has_parent_path()) std::filesystem::create_directories(path.parent_path(), error);
    if (error) return SaveResult::Failed;
    auto temporary = path; temporary += ".tmp";
    std::ofstream file(temporary, std::ios::binary | std::ios::trunc);
    if (!file) return SaveResult::Failed;
    file.write(reinterpret_cast<const char*>(header.data()), header.size());
    file.write(reinterpret_cast<const char*>(data.data()), std::streamsize(data.size()));
    file.close();
    if (file) std::filesystem::rename(temporary, path, error);
    if (!file || error) {
        std::error_code ignored;
        std::filesystem::remove(temporary, ignored);
        return SaveResult::Failed;
    }
    if (saved_hash) *saved_hash = hash;
    return SaveResult::Written;
}
// Retain the boolean API for callers interested only in actual writes.
inline bool Save(const std::filesystem::path& path, std::span<const std::uint8_t> data,
                 const Identity& id, std::uint64_t* saved_hash = nullptr) {
    return Checkpoint(path, data, id, saved_hash) == SaveResult::Written;
}
} // namespace Vulkan::DriverCacheFile
