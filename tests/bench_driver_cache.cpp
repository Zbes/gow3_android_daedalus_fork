// Exercise the same 60 MiB synthetic Vulkan cache in separate processes.
// Host CPU and filesystem numbers are not Android frame or power measurements.
#include "driver_cache_file.h"
#include <chrono>
#include <cstdio>
#include <cstring>
#include <sys/resource.h>
using namespace Vulkan::DriverCacheFile;
int main(int argc, char** argv) {
    if (argc != 2) return 1;
    const auto file = std::filesystem::path{argv[1]};
    Identity id{0x5143, 830, 26, {1, 2, 3, 4}};
    std::uint32_t prefix[] = {32, 1, id.vendor, id.device};
    std::vector<std::uint8_t> data(60u << 20, 42);
    std::memcpy(data.data(), prefix, sizeof prefix);
    std::memcpy(data.data() + 16, id.uuid.data(), id.uuid.size());
    std::uint64_t saved{};
    using Clock = std::chrono::steady_clock;
    const auto start = Clock::now();
#if ORIGINAL
    const auto hash = Checksum(data);
    if (hash == saved || !Save(file,data,id)) return 2;
    saved = hash;
#else
    if (!Save(file,data,id,&saved)) return 2;
#endif
    const auto end = Clock::now();
    struct rusage stats{};
    if (getrusage(RUSAGE_SELF, &stats) != 0) return 3;
    const auto restored = Load(file,id);
    const auto loaded = Clock::now();
    if (restored != data || saved != Checksum(restored)) return 4;
    std::printf("%.3f %.3f %.2f\n",std::chrono::duration<double,std::milli>(end-start).count(),
        std::chrono::duration<double,std::milli>(loaded-end).count(),stats.ru_maxrss/1024.0);
}
