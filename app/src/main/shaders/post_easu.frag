// SPDX-License-Identifier: MPL-2.0

#version 460

// AMD FidelityFX Super Resolution 1.0 - edge adaptive spatial upsampling (EASU), a port of the reference implementation (MIT licensed, Copyright (c) 2021 Advanced Micro Devices, Inc.)

layout (set = 0, binding = 0) uniform sampler2D source;

layout (push_constant) uniform Constants {
    vec4 con0;
    vec4 con1;
    vec4 con2;
    vec4 con3;
} pc;

layout (location = 0) in vec2 uv;
layout (location = 0) out vec4 outColor;

// Accumulates the direction and the length of the edge for one of the four bilinear quadrants
void easuSet(inout vec2 dir, inout float len, vec2 pp, bool biS, bool biT, bool biU, bool biV, float lA, float lB, float lC, float lD, float lE) {
    float w = 0.0;
    if (biS)
        w = (1.0 - pp.x) * (1.0 - pp.y);
    if (biT)
        w = pp.x * (1.0 - pp.y);
    if (biU)
        w = (1.0 - pp.x) * pp.y;
    if (biV)
        w = pp.x * pp.y;

    float dc = lD - lC;
    float cb = lC - lB;
    float lenX = max(abs(dc), abs(cb));
    lenX = lenX > 0.0 ? 1.0 / lenX : 0.0;
    float dirX = lD - lB;
    dir.x += dirX * w;
    lenX = clamp(abs(dirX) * lenX, 0.0, 1.0);
    lenX *= lenX;
    len += lenX * w;

    float ec = lE - lC;
    float ca = lC - lA;
    float lenY = max(abs(ec), abs(ca));
    lenY = lenY > 0.0 ? 1.0 / lenY : 0.0;
    float dirY = lE - lA;
    dir.y += dirY * w;
    lenY = clamp(abs(dirY) * lenY, 0.0, 1.0);
    lenY *= lenY;
    len += lenY * w;
}

// Filtering for one tap
void easuTap(inout vec3 aC, inout float aW, vec2 offset, vec2 dir, vec2 len, float lob, float clp, vec3 c) {
    // Rotate and scale the offset to be aligned with the edge
    vec2 v;
    v.x = (offset.x * dir.x) + (offset.y * dir.y);
    v.y = (offset.x * -dir.y) + (offset.y * dir.x);
    v *= len;

    // Distance squared, limited to the window
    float d2 = v.x * v.x + v.y * v.y;
    d2 = min(d2, clp);

    // Approximation of lanczos2 without sin() or rcp()
    float wB = (2.0 / 5.0) * d2 - 1.0;
    float wA = lob * d2 - 1.0;
    wB *= wB;
    wA *= wA;
    wB = (25.0 / 16.0) * wB - (25.0 / 16.0 - 1.0);
    float w = wB * wA;

    aC += c * w;
    aW += w;
}

void main() {
    // Position of the output pixel in the input
    vec2 ip = floor(gl_FragCoord.xy);
    vec2 pp = ip * pc.con0.xy + pc.con0.zw;
    vec2 fp = floor(pp);
    pp -= fp;

    // 12 tap kernel:
    //    b c
    //  e f g h
    //  i j k l
    //    n o
    vec2 p0 = fp * pc.con1.xy + pc.con1.zw;
    vec2 p1 = p0 + pc.con2.xy;
    vec2 p2 = p0 + pc.con2.zw;
    vec2 p3 = p0 + pc.con3.xy;
    vec4 bczzR = textureGather(source, p0, 0);
    vec4 bczzG = textureGather(source, p0, 1);
    vec4 bczzB = textureGather(source, p0, 2);
    vec4 ijfeR = textureGather(source, p1, 0);
    vec4 ijfeG = textureGather(source, p1, 1);
    vec4 ijfeB = textureGather(source, p1, 2);
    vec4 klhgR = textureGather(source, p2, 0);
    vec4 klhgG = textureGather(source, p2, 1);
    vec4 klhgB = textureGather(source, p2, 2);
    vec4 zzonR = textureGather(source, p3, 0);
    vec4 zzonG = textureGather(source, p3, 1);
    vec4 zzonB = textureGather(source, p3, 2);

    // Luma times two
    vec4 bczzL = bczzB * 0.5 + (bczzR * 0.5 + bczzG);
    vec4 ijfeL = ijfeB * 0.5 + (ijfeR * 0.5 + ijfeG);
    vec4 klhgL = klhgB * 0.5 + (klhgR * 0.5 + klhgG);
    vec4 zzonL = zzonB * 0.5 + (zzonR * 0.5 + zzonG);
    float bL = bczzL.x;
    float cL = bczzL.y;
    float iL = ijfeL.x;
    float jL = ijfeL.y;
    float fL = ijfeL.z;
    float eL = ijfeL.w;
    float kL = klhgL.x;
    float lL = klhgL.y;
    float hL = klhgL.z;
    float gL = klhgL.w;
    float oL = zzonL.z;
    float nL = zzonL.w;

    // Direction and length of the edge
    vec2 dir = vec2(0.0);
    float len = 0.0;
    easuSet(dir, len, pp, true, false, false, false, bL, eL, fL, gL, jL);
    easuSet(dir, len, pp, false, true, false, false, cL, fL, gL, hL, kL);
    easuSet(dir, len, pp, false, false, true, false, fL, iL, jL, kL, nL);
    easuSet(dir, len, pp, false, false, false, true, gL, jL, kL, lL, oL);

    // Normalize the direction, and clean up values that are close to zero
    vec2 dir2 = dir * dir;
    float dirR = dir2.x + dir2.y;
    bool zro = dirR < (1.0 / 32768.0);
    dirR = inversesqrt(max(dirR, 1.0 / 32768.0));
    dirR = zro ? 1.0 : dirR;
    dir.x = zro ? 1.0 : dir.x;
    dir *= vec2(dirR);

    // Transform the length from {0 to 2} to {0 to 1}, and shape it with a square
    len = len * 0.5;
    len *= len;

    // Stretch the kernel from 1.0 horizontally and vertically to sqrt(2.0) on the diagonals
    float stretch = (dir.x * dir.x + dir.y * dir.y) / max(abs(dir.x), abs(dir.y));

    // Anisotropic length after rotation
    vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);

    // The window shifts from +/-sqrt(2.0) to slightly beyond 2.0 depending on the amount of edge
    float lob = 0.5 + ((1.0 / 4.0 - 0.04) - 0.5) * len;
    float clp = 1.0 / lob;

    // Min and max of the 4 nearest taps, used to avoid ringing
    vec3 min4 = min(min(vec3(ijfeR.z, ijfeG.z, ijfeB.z), vec3(klhgR.w, klhgG.w, klhgB.w)), min(vec3(ijfeR.y, ijfeG.y, ijfeB.y), vec3(klhgR.x, klhgG.x, klhgB.x)));
    vec3 max4 = max(max(vec3(ijfeR.z, ijfeG.z, ijfeB.z), vec3(klhgR.w, klhgG.w, klhgB.w)), max(vec3(ijfeR.y, ijfeG.y, ijfeB.y), vec3(klhgR.x, klhgG.x, klhgB.x)));

    // Accumulation of all of the taps
    vec3 aC = vec3(0.0);
    float aW = 0.0;
    easuTap(aC, aW, vec2( 0.0, -1.0) - pp, dir, len2, lob, clp, vec3(bczzR.x, bczzG.x, bczzB.x)); // b
    easuTap(aC, aW, vec2( 1.0, -1.0) - pp, dir, len2, lob, clp, vec3(bczzR.y, bczzG.y, bczzB.y)); // c
    easuTap(aC, aW, vec2(-1.0,  1.0) - pp, dir, len2, lob, clp, vec3(ijfeR.x, ijfeG.x, ijfeB.x)); // i
    easuTap(aC, aW, vec2( 0.0,  1.0) - pp, dir, len2, lob, clp, vec3(ijfeR.y, ijfeG.y, ijfeB.y)); // j
    easuTap(aC, aW, vec2( 0.0,  0.0) - pp, dir, len2, lob, clp, vec3(ijfeR.z, ijfeG.z, ijfeB.z)); // f
    easuTap(aC, aW, vec2(-1.0,  0.0) - pp, dir, len2, lob, clp, vec3(ijfeR.w, ijfeG.w, ijfeB.w)); // e
    easuTap(aC, aW, vec2( 1.0,  1.0) - pp, dir, len2, lob, clp, vec3(klhgR.x, klhgG.x, klhgB.x)); // k
    easuTap(aC, aW, vec2( 2.0,  1.0) - pp, dir, len2, lob, clp, vec3(klhgR.y, klhgG.y, klhgB.y)); // l
    easuTap(aC, aW, vec2( 2.0,  0.0) - pp, dir, len2, lob, clp, vec3(klhgR.z, klhgG.z, klhgB.z)); // h
    easuTap(aC, aW, vec2( 1.0,  0.0) - pp, dir, len2, lob, clp, vec3(klhgR.w, klhgG.w, klhgB.w)); // g
    easuTap(aC, aW, vec2( 1.0,  2.0) - pp, dir, len2, lob, clp, vec3(zzonR.z, zzonG.z, zzonB.z)); // o
    easuTap(aC, aW, vec2( 0.0,  2.0) - pp, dir, len2, lob, clp, vec3(zzonR.w, zzonG.w, zzonB.w)); // n

    // Normalize, and de-ring
    outColor = vec4(min(max4, max(min4, aC / aW)), 1.0);
}
