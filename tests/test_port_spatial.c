// SPDX-License-Identifier: GPL-3.0-or-later
// cc -std=c11 -Wall -Wextra -Werror -pedantic tests/test_port_spatial.c -o /tmp/test_port_spatial && /tmp/test_port_spatial
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include "../gpu/third_party/port_npu/port_spatial.h"

// Inspect the byte stream at the offsets used by Asterwake, independently of
// the producer's C struct layout. No SDK, model files, game data or GPU needed.
static uint32_t word(const uint8_t *p) {
    uint32_t v;
    memcpy(&v, p, sizeof v);
    return v;
}

static float scale(const uint8_t *p) {
    float v;
    memcpy(&v, p, sizeof v);
    return v;
}

static double cubic(double x) {
    if (x < 0) x = -x;
    if (x < 1) return (1.5 * x - 2.5) * x * x + 1;
    if (x < 2) return ((-0.5 * x + 2.5) * x - 4) * x + 2;
    return 0;
}

int main(void) {
    size_t bytes;
    const uint8_t *p = port_spatial_wpack(&bytes);
    assert(p && bytes == 6664 && port_spatial_wpack(NULL) == p);
    assert(memcmp(p, "FSR4WPK1", 8) == 0);
    const uint32_t shape[] = {1, 720, 1280, 4, 360, 640, 36, 4, 1, 0};
    assert(memcmp(p + 8, shape, sizeof shape) == 0);
    assert(scale(p + 48) == 1.0f / 255 && scale(p + 52) == scale(p + 48));
    assert(word(p + 56) == 3 && word(p + 60) == 5328);

    const uint8_t *t = p + 64 + 1056;
    const uint32_t desc[][7] = {
        {0, 0, 1, 720, 1280, 4, 4},
        {1, 3, 6, 6, 4, 36, 4},
        {2, 4, 36, 0, 0, 0, 1},
        {3, 1, 1, 360, 640, 36, 4},
    };
    for (int i = 0; i < 4; ++i)
        assert(memcmp(t + 44 * i, desc[i], sizeof desc[i]) == 0);
    assert(scale(t + 28) == scale(p + 48) && word(t + 32) == 0);
    assert(scale(t + 44 + 28) == 1.0f / 144 && word(t + 44 + 32) == (uint32_t)-128);
    assert(word(t + 44 + 36) == 0 && word(t + 44 + 40) == 5184);
    assert(scale(t + 88 + 28) == scale(t + 28) * scale(t + 44 + 28) && word(t + 88 + 32) == 0);
    assert(word(t + 88 + 36) == 5184 && word(t + 88 + 40) == 144);
    assert(scale(t + 132 + 28) == scale(p + 52) && word(t + 132 + 32) == 0);

    const uint8_t *op = t + 4 * 44;
    const uint32_t conv[] = {1, 0, 1, 2, 3, 3, 2, 2, 1, 0};
    assert(memcmp(op, conv, sizeof conv) == 0);
    const uint8_t *w = op + sizeof conv;
    assert(w + word(p + 60) == p + bytes);
    for (int out = 0; out < 36; ++out) {
        const int px = (out / 4) % 3, py = out / 12;
        const double sx = (px + 0.5) / 1.5 - 0.5;
        const double sy = (py + 0.5) / 1.5 - 0.5;
        assert(word(w + 5184 + 4 * out) == 0);
        int sum = 0, mx = 0, my = 0;
        for (int k = 0; k < 36; ++k) {
            const int x = k % 6 - 2, y = k / 6 - 2;
            for (int in = 0; in < 4; ++in) {
                const int q = w[(k * 4 + in) * 36 + out] - 128;
                if (in != out % 4) {
                    assert(q == 0); // no transfer between color or alpha channels
                    continue;
                }
                const double diff = q - 144 * cubic(x - sx) * cubic(y - sy);
                assert(diff > -0.563 && diff < 0.563);
                sum += q;
                mx += x * q;
                my += y * q;
            }
        }
        // DC and affine ramps. Exact first moments also catch phase order,
        // half-pixel alignment, stride origins and kernel flips.
        assert(sum == 144);
        assert(mx == 96 * px - 24 && my == 96 * py - 24);
        for (int level = 0; level <= 255; ++level) {
            float gain = scale(t + 28) * scale(t + 44 + 28) / scale(t + 132 + 28);
            assert((int)(level * sum * gain + 0.5f) == level);
        }
    }
    puts("PASS: spatial WPK v1, 5184 weights, 36 channel/phase filters, all 256 DC levels");
    return 0;
}
