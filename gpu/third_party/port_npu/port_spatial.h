// SPDX-License-Identifier: GPL-3.0-or-later
#ifndef GOW3_PORT_SPATIAL_H
#define GOW3_PORT_SPATIAL_H

#include <stddef.h>
#include <stdint.h>

// Analytic Catmull-Rom 3:2 reconstruction for RGBA8. One stride-2 convolution
// emits a 3x3 tile per position. Channel = 4 * (3 * phase_y + phase_x) + rgba.
// The Vulkan consumer unpacks the tile and replaces the outermost tile on
// each edge with a clamped sample, since QNN pads the input with zeros.
//
// Asterwake WPK v1 is little-endian. Match the fixed-width records consumed
// by fsr4_qnn.c without a dependency on its internal types or the QNN SDK.
#if defined(__BYTE_ORDER__) && __BYTE_ORDER__ != __ORDER_LITTLE_ENDIAN__
#error "The spatial WPK requires little-endian storage"
#endif

// QNN HWIO ordering. Each filter acts on exactly one input component.
// q=128 represents zero, with (q - 128) / 144 the real coefficient.
#define PORT_SPATIAL_R(v) 128 + (v), 128, 128, 128
#define PORT_SPATIAL_G(v) 128, 128 + (v), 128, 128
#define PORT_SPATIAL_B(v) 128, 128, 128 + (v), 128
#define PORT_SPATIAL_A(v) 128, 128, 128, 128 + (v)
#define PORT_SPATIAL_PHASES(fn,a,b,c,d,e,f,g,h,i) \
    { fn(a), fn(b), fn(c), fn(d), fn(e), fn(f), fn(g), fn(h), fn(i) }
#define PORT_SPATIAL_TAP(...) { \
    PORT_SPATIAL_PHASES(PORT_SPATIAL_R, __VA_ARGS__), \
    PORT_SPATIAL_PHASES(PORT_SPATIAL_G, __VA_ARGS__), \
    PORT_SPATIAL_PHASES(PORT_SPATIAL_B, __VA_ARGS__), \
    PORT_SPATIAL_PHASES(PORT_SPATIAL_A, __VA_ARGS__) }

static inline const uint8_t *port_spatial_wpack(size_t *size) {
    struct PortSpatialTensor {
        uint32_t id, kind, dims[4], rank;
        float scale;
        int32_t offset;
        uint32_t data_offset, data_size;
    };
    struct PortSpatialPack {
        uint64_t magic;
        uint32_t version, input[3], output[3], tensor_count, op_count, input_id;
        float input_scale, output_scale;
        uint32_t output_id, payload_bytes;
        uint8_t reserved[1056];
        struct PortSpatialTensor tensors[4];
        uint32_t op[10];
        uint8_t weights[36][4][36];
        int32_t bias[36];
    };
#ifdef __cplusplus
    static_assert(offsetof(PortSpatialPack, weights) == 1336 && sizeof(PortSpatialPack) == 6664,
                  "WPK v1 layout mismatch");
#else
    _Static_assert(offsetof(struct PortSpatialPack, weights) == 1336 &&
                   sizeof(struct PortSpatialPack) == 6664, "WPK v1 layout mismatch");
#endif
    static const struct PortSpatialPack pack = {
        UINT64_C(0x314b505734525346), 1, {720, 1280, 4}, {360, 640, 36}, 4, 1, 0,
        1.0f / 255, 1.0f / 255, 3, 5184 + 144,
        {0},
        {
            {0, 0, {1, 720, 1280, 4}, 4, 1.0f / 255, 0, 0, 0},      // input u8
            {1, 3, {6, 6, 4, 36}, 4, 1.0f / 144, -128, 0, 5184},    // filter u8
            {2, 4, {36, 0, 0, 0}, 1, (1.0f / 255) * (1.0f / 144), 0, 5184, 144}, // bias s32
            {3, 1, {1, 360, 640, 36}, 4, 1.0f / 255, 0, 0, 0},      // output u8
        },
        {1, 0, 1, 2, 3, 3, 2, 2, 1, 0}, // Conv2d(0,1,2) -> 3, stride=2 pad=2 groups=1
        {
            // Source centers for phases p=0,1,2 relative to 2 * block:
            // (p + 0.5) * 2/3 - 0.5 = {-1/6, 1/2, 7/6}. Evaluate the
            // separable cubic with a=-1/2 on [-2,3] in each axis. Quantize
            // its outer products in units of 1/144, minimizing squared error
            // subject to exact DC gain and first moments. Reflect/transpose
            // the corner, side and center kernels for the other phases.
            // Each row below is one (ky,kx) tap with 9 subpixel coefficients.
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP( -2,  -1,   0,   0,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP(  0,  -1,  -2,   0,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),

            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP(  3,  -1,   0,  -1,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP( 18,  11,  -1,  -9,  -5,   1,   0,   0,   0),
            PORT_SPATIAL_TAP( -1,  11,  18,   1,  -5,  -9,   0,   0,   0),
            PORT_SPATIAL_TAP(  0,  -1,   3,   0,   0,  -1,   0,   0,   0),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),

            PORT_SPATIAL_TAP( -2,   0,   0,  -1,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP( 18,  -9,   0,  11,  -5,   0,  -1,   1,   0),
            PORT_SPATIAL_TAP(126,  76,  -8,  76,  46,  -5,  -8,  -5,   1),
            PORT_SPATIAL_TAP( -8,  76, 126,  -5,  46,  76,   1,  -5,  -8),
            PORT_SPATIAL_TAP(  0,  -9,  18,   0,  -5,  11,   0,   1,  -1),
            PORT_SPATIAL_TAP(  0,   0,  -2,   0,   0,  -1,   0,   0,   0),

            PORT_SPATIAL_TAP(  0,   0,   0,  -1,   0,   0,  -2,   0,   0),
            PORT_SPATIAL_TAP( -1,   1,   0,  11,  -5,   0,  18,  -9,   0),
            PORT_SPATIAL_TAP( -8,  -5,   1,  76,  46,  -5, 126,  76,  -8),
            PORT_SPATIAL_TAP(  1,  -5,  -8,  -5,  46,  76,  -8,  76, 126),
            PORT_SPATIAL_TAP(  0,   1,  -1,   0,  -5,  11,   0,  -9,  18),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,  -1,   0,   0,  -2),

            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP(  0,   0,   0,  -1,   0,   0,   3,  -1,   0),
            PORT_SPATIAL_TAP(  0,   0,   0,  -9,  -5,   1,  18,  11,  -1),
            PORT_SPATIAL_TAP(  0,   0,   0,   1,  -5,  -9,  -1,  11,  18),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,  -1,   0,  -1,   3),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),

            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,  -2,  -1,   0),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,  -1,  -2),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),
            PORT_SPATIAL_TAP(  0,   0,   0,   0,   0,   0,   0,   0,   0),
        },
        {0}
    };
    if (size) *size = sizeof(pack);
    return (const uint8_t *)&pack;
}

#undef PORT_SPATIAL_TAP
#undef PORT_SPATIAL_PHASES
#undef PORT_SPATIAL_A
#undef PORT_SPATIAL_B
#undef PORT_SPATIAL_G
#undef PORT_SPATIAL_R
#endif
