// SPDX-License-Identifier: MPL-2.0

#version 460

// Fast approximate anti-aliasing (FXAA), based on the public domain implementation by Timothy Lottes

layout (set = 0, binding = 0) uniform sampler2D source;

layout (push_constant) uniform Constants {
    vec2 rcpFrame; //!< 1 / the size of the source in pixels
} pc;

layout (location = 0) in vec2 uv;
layout (location = 0) out vec4 outColor;

const float ReduceMin = 1.0 / 128.0;
const float ReduceMul = 1.0 / 8.0;
const float SpanMax = 8.0;

void main() {
    vec3 rgbNW = texture(source, uv + vec2(-1.0, -1.0) * pc.rcpFrame).rgb;
    vec3 rgbNE = texture(source, uv + vec2(1.0, -1.0) * pc.rcpFrame).rgb;
    vec3 rgbSW = texture(source, uv + vec2(-1.0, 1.0) * pc.rcpFrame).rgb;
    vec3 rgbSE = texture(source, uv + vec2(1.0, 1.0) * pc.rcpFrame).rgb;
    vec3 rgbM = texture(source, uv).rgb;

    vec3 luma = vec3(0.299, 0.587, 0.114);
    float lumaNW = dot(rgbNW, luma);
    float lumaNE = dot(rgbNE, luma);
    float lumaSW = dot(rgbSW, luma);
    float lumaSE = dot(rgbSE, luma);
    float lumaM = dot(rgbM, luma);
    float lumaMin = min(lumaM, min(min(lumaNW, lumaNE), min(lumaSW, lumaSE)));
    float lumaMax = max(lumaM, max(max(lumaNW, lumaNE), max(lumaSW, lumaSE)));

    vec2 dir;
    dir.x = -((lumaNW + lumaNE) - (lumaSW + lumaSE));
    dir.y = ((lumaNW + lumaSW) - (lumaNE + lumaSE));

    float dirReduce = max((lumaNW + lumaNE + lumaSW + lumaSE) * (0.25 * ReduceMul), ReduceMin);
    float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
    dir = min(vec2(SpanMax), max(vec2(-SpanMax), dir * rcpDirMin)) * pc.rcpFrame;

    vec3 rgbA = 0.5 * (texture(source, uv + dir * (1.0 / 3.0 - 0.5)).rgb + texture(source, uv + dir * (2.0 / 3.0 - 0.5)).rgb);
    vec3 rgbB = rgbA * 0.5 + 0.25 * (texture(source, uv + dir * -0.5).rgb + texture(source, uv + dir * 0.5).rgb);
    float lumaB = dot(rgbB, luma);

    outColor = vec4((lumaB < lumaMin || lumaB > lumaMax) ? rgbA : rgbB, 1.0);
}
