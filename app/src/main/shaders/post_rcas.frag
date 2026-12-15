// SPDX-License-Identifier: MPL-2.0

#version 460

// AMD FidelityFX Super Resolution 1.0 - robust contrast adaptive sharpening (RCAS), a port of the reference implementation (MIT licensed, Copyright (c) 2021 Advanced Micro Devices, Inc.)

layout (set = 0, binding = 0) uniform sampler2D source;

layout (push_constant) uniform Constants {
    float sharpness; //!< 1.0 is the sharpest, every halving of this value is one stop less sharp
} pc;

layout (location = 0) in vec2 uv;
layout (location = 0) out vec4 outColor;

const float RcasLimit = 0.25 - (1.0 / 16.0);

vec3 load(ivec2 position, ivec2 size) {
    return texelFetch(source, clamp(position, ivec2(0), size - ivec2(1)), 0).rgb;
}

void main() {
    // Uses a minimal 3x3 neighborhood:
    //    b
    //  d e f
    //    h
    ivec2 size = textureSize(source, 0);
    ivec2 sp = ivec2(gl_FragCoord.xy);
    vec3 b = load(sp + ivec2(0, -1), size);
    vec3 d = load(sp + ivec2(-1, 0), size);
    vec3 e = load(sp, size);
    vec3 f = load(sp + ivec2(1, 0), size);
    vec3 h = load(sp + ivec2(0, 1), size);

    // Min and max of the ring
    vec3 mn4 = min(min(b, d), min(f, h));
    vec3 mx4 = max(max(b, d), max(f, h));

    // Limiters
    vec2 peakC = vec2(1.0, -4.0);
    vec3 hitMin = min(mn4, e) / max(4.0 * mx4, vec3(1e-6));
    vec3 hitMax = (peakC.x - max(mx4, e)) / min(4.0 * mn4 + peakC.y, vec3(-1e-6));
    vec3 lobeRgb = max(-hitMin, hitMax);
    float lobe = max(-RcasLimit, min(max(lobeRgb.r, max(lobeRgb.g, lobeRgb.b)), 0.0)) * pc.sharpness;

    // Resolve
    float rcpL = 1.0 / (4.0 * lobe + 1.0);
    outColor = vec4((lobe * b + lobe * d + lobe * h + lobe * f + e) * rcpL, 1.0);
}
