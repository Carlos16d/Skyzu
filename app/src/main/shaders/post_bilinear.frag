// SPDX-License-Identifier: MPL-2.0

#version 460

layout (set = 0, binding = 0) uniform sampler2D source;

layout (location = 0) in vec2 uv;
layout (location = 0) out vec4 outColor;

void main() {
    outColor = vec4(texture(source, uv).rgb, 1.0);
}
