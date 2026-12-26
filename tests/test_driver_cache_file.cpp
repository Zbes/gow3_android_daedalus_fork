// SPDX-License-Identifier: GPL-2.0-or-later
#include "video_core/renderer_vulkan/driver_cache_file.h"
#include <cassert>
#include <cstdio>
#include <iterator>
#include <chrono>

using namespace Vulkan::DriverCacheFile;
namespace fs = std::filesystem;
int main() {
    const auto root = fs::temp_directory_path() /
        ("gow3-gdc-" + std::to_string(std::chrono::steady_clock::now().time_since_epoch().count()));
    assert(fs::create_directory(root));
    const auto file = root / "0.bin";
    const auto temporary = root / "0.bin.tmp";
    Identity id{0x5143, 830, 26, {1,2,3,4}};
    const std::uint32_t vk[] = {32, 1, id.vendor, id.device};
    std::vector<std::uint8_t> data(65539, 42);
    std::memcpy(data.data(), vk, 16);
    std::memcpy(data.data() + 16, id.uuid.data(), 16);
    const auto legacy = [&] {
        std::vector<std::uint8_t> bytes;
        const auto add = [&](auto v) {
            const auto* b = reinterpret_cast<const std::uint8_t*>(&v);
            bytes.insert(bytes.end(), b, b + sizeof(v));
        };
        add(std::uint32_t{0x31434447});
        add(id.vendor); add(id.device); add(id.driver);
        bytes.insert(bytes.end(), id.uuid.begin(), id.uuid.end());
        add(std::uint64_t(data.size())); add(Checksum(data));
        bytes.insert(bytes.end(), data.begin(), data.end());
        return bytes;
    };
    const auto v1 = legacy();
    assert(v1 == Encode(data,id) && data == Decode(v1,id));
    std::uint64_t saved = 0;
    assert(Save(file,data,id,&saved) && saved == Checksum(data));
    {
        std::ifstream in(file, std::ios::binary);
        std::vector<std::uint8_t> actual{std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>()};
        assert(actual == v1);
    }
    assert(!Save(file,data,id,&saved) && Load(file,id) == data);
    auto different = id;
    ++different.driver;
    assert(Load(file,different).empty());
    const auto old_hash = saved;
    const auto previous = data;
    data.back() ^= 1;
    assert(fs::create_directory(temporary));
    assert(!Save(file,data,id,&saved) && saved == old_hash);
    assert(Load(file,id) == previous);
    assert(fs::remove(temporary));
    assert(Save(file,data,id,&saved) && saved != old_hash && !fs::exists(temporary));
    assert(Load(file,id) == data);
    auto bad = data;
    bad[0] = 0;
    assert(!Save(file,bad,id) && Load(file,id) == data);
    for (auto offset : {0,4,8,12,16,32,40,48,65538}) {
        auto corrupted = v1;
        corrupted[offset] ^= 1;
        std::ofstream out(file, std::ios::binary | std::ios::trunc);
        out.write(reinterpret_cast<const char*>(corrupted.data()),corrupted.size());
        out.close();
        assert(Load(file,id).empty() && Decode(corrupted,id).empty());
    }
    fs::resize_file(file,79);
    assert(Load(file,id).empty());
    assert(fs::remove(file) && fs::remove(root));
    std::puts("PASS: legacy GDC1 byte identity, one-pass checkpoints, failed write, replacement and corruption");
}
