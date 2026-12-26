// SPDX-License-Identifier: GPL-3.0-or-later
// Shared by the direct fragment path and the RGBA16F compatibility path.
vec3 edgeSample(ivec2 pos) {
    ivec2 xy = clamp(pos, ivec2(0), ivec2(1279,719));
    return unpackUnorm4x8(pixels[xy.y*1280 + xy.x]).rgb;
}

vec3 npuLinear(ivec2 xy, uint tensorBase) {
    ivec2 blockXY = xy / 3;
    ivec2 phase = xy % 3;
    uint pixel = uint((blockXY.y*640 + blockXY.x)*9 + phase.y*3 + phase.x);
    vec3 c = unpackUnorm4x8(pixels[tensorBase + pixel]).rgb;
    // Clamp at the border instead of reading the convolution's zero padding.
    // Read the exact paired input, never the following frame.
    if (blockXY.x == 0 || blockXY.y == 0 || blockXY.x == 639 || blockXY.y == 359) {
        vec2 p = (vec2(xy)+0.5)*(2.0/3.0)-0.5;
        ivec2 i = ivec2(floor(p));
        vec2 t = fract(p);
        c = mix(mix(edgeSample(i),edgeSample(i+ivec2(1,0)),t.x),
                mix(edgeSample(i+ivec2(0,1)),edgeSample(i+ivec2(1,1)),t.x),t.y);
    }
    return c*c;
}
