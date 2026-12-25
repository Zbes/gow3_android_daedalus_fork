# SPDX-License-Identifier: GPL-2.0-or-later
"""Exercise production cache lookup and warm-up cadence without a game or GPU."""
from pathlib import Path
import subprocess
import tempfile
import unittest

CORE = Path(__file__).resolve().parents[1] / 'gpu/shadps4/video_core'


class RendererPerfTests(unittest.TestCase):
    def test_lookup_and_batch_cadence(self):
        cache = (CORE / 'texture_cache/texture_cache.cpp').read_text()
        start = cache.index('ImageId TextureCache::FindImageFromRange(')
        lookup = cache[start:cache.index('\n}', start)+2]
        pipelines = (CORE / 'renderer_vulkan/vk_pipeline_serialization.cpp').read_text()
        start = pipelines.index('void PipelineCache::PumpWarmUp() {')
        end = pipelines.index('    const auto pump_started', start)
        gate = pipelines[start:end].replace('std::chrono::steady_clock::now()', 'tick')
        self.assertLess(end, pipelines.index('warm.built.Take(', start))
        self.assertLess(end, pipelines.index('warm.read.Take(', start))
        program = r'''
#include <cassert>
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <vector>
using namespace std::chrono_literals;
struct PipelineCache {
    using Time = std::chrono::steady_clock::time_point;
    struct Warmup { Time last_batch{}; bool finished = false; } warmup;
    Warmup* background = &warmup;
    Time tick{};
    int takes = 0;
    void PumpWarmUp();
};
GATE
    ++takes;
}

using VAddr = std::uint64_t;
using ImageId = unsigned;
using ImageIds = std::vector<ImageId>;
using s32 = int;
enum ImageFlagBits { Picked = 1 };
struct Image {
    struct { VAddr guest_address; size_t guest_size; } info;
    unsigned flags = 0;
    bool safe = true;
    bool Overlaps(VAddr a, size_t n) const {
        return info.guest_address < a + n && a < info.guest_address + info.guest_size;
    }
    bool SafeToDownload() const { return safe; }
};
struct TextureCache {
    struct Traits { static constexpr unsigned PageBits = 20; };
    struct {
        ImageIds first{1,2,3,4};
        unsigned probes = 0;
        const ImageIds* find(VAddr page) {
            ++probes;
            return page == 1 ? &first : nullptr;
        }
    } page_table;
    Image slot_images[5] = {{}, {{0x100001,64}}, {{0x100002,128}},
                            {{0x100002,256},0,false}, {{0x100002,512},Picked}};
    ImageId FindImageFromRange(VAddr, size_t, bool);
};
#define LOG_WARNING(...) ((void)0)
LOOKUP
int main() {
    PipelineCache warm;
    warm.tick += 10ms;
    warm.PumpWarmUp();
    for (int i=0; i<3999; ++i) {
        warm.tick += 1us;
        warm.PumpWarmUp();
    }
    assert(warm.takes == 1);
    warm.tick += 1us;
    warm.PumpWarmUp();
    assert(warm.takes == 2);
    warm.tick += 4ms;
    warm.warmup.finished = true;
    warm.PumpWarmUp();
    warm.background = nullptr;
    warm.PumpWarmUp();
    assert(warm.takes == 2);

    TextureCache cache;
    constexpr VAddr start = 0x100002;
    assert(cache.FindImageFromRange(start,32 << 20,true) == 2);
    assert(cache.page_table.probes == 1);
    assert(cache.FindImageFromRange(start,256,false) == 3);
    assert(cache.FindImageFromRange(start,128,false) == 2);
    assert(cache.FindImageFromRange(start,512,false) == 0);
    assert(cache.FindImageFromRange(start,0,true) == 0);
    assert(cache.FindImageFromRange(start+1,64,true) == 0);
    assert(cache.FindImageFromRange(0x200000,64,true) == 0);
}
'''.replace('GATE', gate).replace('LOOKUP', lookup)
        with tempfile.TemporaryDirectory() as temp:
            exe = Path(temp) / 'test-renderer-perf'
            subprocess.run(['c++', '-std=c++20', '-O2', '-x', 'c++', '-', '-o', str(exe)],
                           input=program, text=True, check=True)
            subprocess.run([str(exe)], check=True)
        print('PASS: 4 ms warm-up batches and single-page exact texture lookup')


if __name__ == '__main__':
    unittest.main()
