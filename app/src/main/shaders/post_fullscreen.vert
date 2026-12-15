// SPDX-License-Identifier: MPL-2.0

#version 460

layout (location = 0) out vec2 uv;

// A single triangle that covers the whole screen, no vertex buffers are needed
void main() {
    vec2 position = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
    uv = position;
    gl_Position = vec4(position * 2.0 - 1.0, 0.0, 1.0);
}
