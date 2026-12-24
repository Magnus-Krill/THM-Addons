#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform LineData {
    vec2 u_ScreenSize;
    float u_Width;
};

layout(location = 0) in vec4 v_Color;
layout(location = 1) in vec2 v_Pixel;
layout(location = 2) flat in float v_Length;

layout(location = 0) out vec4 fragColor;

void main() {
    // Distance to the segment, so both ends are round.
    float beyond = max(max(-v_Pixel.x, v_Pixel.x - v_Length), 0.0);
    float distance = length(vec2(beyond, v_Pixel.y));
    // Below one pixel the line fades instead of breaking up.
    float coverage = clamp(max(u_Width, 1.0) * 0.5 + 0.5 - distance, 0.0, 1.0) * min(u_Width, 1.0);
    if (coverage <= 0.0) discard;
    fragColor = vec4(v_Color.rgb, v_Color.a * coverage);
}
