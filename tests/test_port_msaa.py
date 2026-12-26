# SPDX-License-Identifier: GPL-2.0-or-later
"""Compile the production register/descriptor accessors with synthetic registers."""
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / "gpu/shadps4"
GPU = CORE / "video_core/amdgpu"


def methods(filename, first, end):
    source = (GPU / filename).read_text(encoding="utf-8")
    start = source.index(first)
    return source[start:source.index(end, start)]


class PortMsaa(unittest.TestCase):
    def test_host_and_guest_layouts(self):
        program = r'''
#include "video_core/amdgpu/port_msaa.h"
#include <cassert>
#include <initializer_list>
namespace AmdGpu {
using u32 = unsigned;
enum class ImageType { Color2D, Color2DArray, Cube, Color2DMsaa, Color2DMsaaArray };
struct Image {
    ImageType type;
    unsigned last_level;
''' + methods("resource.h", "bool IsGuestMsaa()", "DataFormat GetDataFmt()") + r'''
};
struct Color {
    struct { unsigned num_fragments_log2; } attrib;
''' + methods("regs_color.h", "u32 NumSamples()", "u32 BaseSlice()") + r'''
};
struct Depth {
    struct { unsigned num_samples; } z_info;
''' + methods("regs_depth.h", "u32 NumSamples()", "u32 NumBits()") + r'''
};
struct AA {
    unsigned msaa_num_samples;
''' + methods("regs_primitive.h", "u32 NumSamples()", "};") + r'''
};
}
int main() {
    using namespace AmdGpu;
    using enum ImageType;
    for (bool enabled : {false, true}) {
        PortMsaa::single_sample.store(enabled);
        for (unsigned n = 1; n <= 3; ++n) {
            const Color color{{n}};
            const Depth depth{{n}};
            const AA aa{n};
            const Image image{Color2DMsaa, n}, array{Color2DMsaaArray, n};
            const Image mip{Color2D, n};
            const unsigned guest = 1u << n;
            const unsigned host = enabled ? 1 : guest;
            assert(depth.GuestNumSamples() == guest && color.GuestNumSamples() == guest);
            assert(image.GuestNumSamples() == guest && array.GuestNumSamples() == guest);
            assert(image.NumLevels() == 1 && array.NumLevels() == 1);
            assert(color.NumSamples() == host && depth.NumSamples() == host);
            assert(aa.NumSamples() == host && image.NumSamples() == host);
            assert(array.NumSamples() == host && mip.NumSamples() == 1);
            assert(mip.NumLevels() == n + 1 && mip.GetType() == Color2D);
            assert(image.GetType() == (enabled ? Color2D : Color2DMsaa));
            assert(array.GetType() == (enabled ? Color2DArray : Color2DMsaaArray));
        }
    }
}
'''
        with tempfile.TemporaryDirectory() as tmp:
            binary = Path(tmp) / "msaa"
            snippet = Path(tmp) / "registers.cpp"
            snippet.write_text(program, encoding="utf-8")
            for source in [ROOT / "tests/test_port_msaa.cpp", snippet]:
                subprocess.run(["c++", "-std=c++20", "-I", str(CORE), str(source),
                                "-o", str(binary)], check=True)
                subprocess.run([str(binary)], check=True)


if __name__ == "__main__":
    unittest.main()
