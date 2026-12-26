// SPDX-FileCopyrightText: Copyright 2024 shadPS4 Emulator Project
// SPDX-License-Identifier: GPL-2.0-or-later

#version 450

#if defined(PORT_FSR1) || defined(PORT_SGSR1) || defined(PORT_NPU15)
#extension GL_GOOGLE_include_directive : require
#endif

#ifdef PORT_FSR1
#define A_GPU 1
#define A_GLSL 1
#include "fsr/ffx_a.h"
#endif

layout (location = 0) in vec2 uv;
layout (location = 0) out vec4 color;

#ifdef PORT_NPU15
layout (set = 0, binding = 1, std430) readonly buffer Tensor { uint pixels[]; };
#include "npu15_decode.glsl"
#else
layout (binding = 0) uniform sampler2D texSampler;
#endif

layout (push_constant) uniform settings {
    float gamma;
    bool hdr;
    bool srgb_input;
#ifdef PORT_FSR1
    uint output_width;
    uint output_height;
#endif
} pp;

const float cutoff = 0.0031308, a = 1.055, b = 0.055, d = 12.92;
vec3 gamma(vec3 rgb) {
    return mix(
        a * pow(rgb, vec3(1.0 / (2.4 + 1.0 - pp.gamma))) - b,
        d * rgb / pp.gamma,
        lessThan(rgb, vec3(cutoff))
    );
}

// Exact inverse of gamma() at unit gamma, for buffers that are sRGB encoded but must be sampled
// through a UNORM view because Vulkan has no sRGB variant of the 10-bit format.
vec3 degamma(vec3 rgb) {
    return mix(
        pow(max(rgb + b, 0.0) / a, vec3(2.4)),
        rgb / d,
        lessThan(rgb, vec3(d * cutoff))
    );
}

#if defined(PORT_FSR1)
// FP32 EASU works on perceptual values. The Vulkan sRGB view decodes to linear
// on fetch, whereas the 10-bit UNORM path already supplies encoded samples.
vec4 easuInput(vec4 v) {
    return pp.srgb_input ? v : sqrt(max(v, vec4(0.0)));
}
#define FSR_EASU_F 1
AF4 FsrEasuRF(AF2 p) { return easuInput(textureGather(texSampler, p, 0)); }
AF4 FsrEasuGF(AF2 p) { return easuInput(textureGather(texSampler, p, 1)); }
AF4 FsrEasuBF(AF2 p) { return easuInput(textureGather(texSampler, p, 2)); }
#include "fsr/ffx_fsr1.h"

vec3 upscale() {
    vec2 sizeIn = vec2(textureSize(texSampler, 0));
    uvec4 c0, c1, c2, c3;
    FsrEasuCon(c0, c1, c2, c3, sizeIn.x, sizeIn.y, sizeIn.x, sizeIn.y,
               float(pp.output_width), float(pp.output_height));
    vec3 filtered;
    // Full-frame, zero-origin viewport with the same orientation as fs_tri.vert.
    FsrEasuF(filtered, uvec2(gl_FragCoord.xy), c0, c1, c2, c3);
    return pp.srgb_input ? filtered : filtered * filtered;
}
#elif defined(PORT_SGSR1)
#define ps0 texSampler
#include "sgsr/sgsr1.h"

vec3 upscale() {
    vec2 sizeIn = vec2(textureSize(texSampler, 0));
    vec4 ViewportInfo[1];
    ViewportInfo[0] = vec4(1.0 / sizeIn, sizeIn);
    vec2 in_TEXCOORD0 = uv;
#define color sgsrColor
#include "sgsr/sgsr1_body.h"
#undef color
    return sgsrColor.xyz;
}
#undef ps0
#endif

void main() {
#ifdef PORT_NPU15
    // Full-frame 1920x1080 SDR only. The tensor stores gamma-2 codes.
    // Its output starts after a 4096-aligned 640x360x36 byte plane.
    vec4 color_linear = vec4(npuLinear(ivec2(gl_FragCoord.xy), 640u*360u*9u), 1.0);
#else
    vec4 color_linear = texture(texSampler, uv);
#endif
#if defined(PORT_FSR1) || defined(PORT_SGSR1)
    vec3 filtered = upscale();
    if (!any(isnan(filtered)) && !any(isinf(filtered))) {
        color_linear.rgb = filtered;
    }
#endif
    if (pp.hdr) {
        color = color_linear;
    } else {
        if (pp.srgb_input) color_linear.rgb = degamma(color_linear.rgb);
        color = vec4(gamma(color_linear.rgb), color_linear.a);
    }
}
