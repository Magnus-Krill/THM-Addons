#version 330
#extension GL_ARB_separate_shader_objects : require

// One instance per line, expanded to a screen-space quad.
layout(location = 0) in vec3 Start;
layout(location = 1) in vec4 StartColor;
layout(location = 2) in vec3 End;
layout(location = 3) in vec4 EndColor;

layout(std140) uniform MeshData {
    mat4 u_Proj;
    mat4 u_ModelView;
};

layout(std140) uniform LineData {
    vec2 u_ScreenSize;
    float u_Width;
};

layout(location = 0) out vec4 v_Color;
layout(location = 1) out vec2 v_Pixel;
layout(location = 2) flat out float v_Length;

const float NEAR = 0.05;

void main() {
    mat4 transform = u_Proj * u_ModelView;
    vec4 a = transform * vec4(Start, 1.0);
    vec4 b = transform * vec4(End, 1.0);
    vec4 colorA = StartColor;
    vec4 colorB = EndColor;

    v_Color = vec4(0.0);
    v_Pixel = vec2(0.0);
    v_Length = 0.0;
    gl_Position = vec4(0.0, 0.0, 0.0, 1.0);
    if (a.w < NEAR && b.w < NEAR) return;

    // A point behind the camera would project mirrored.
    if (a.w < NEAR) {
        float t = (NEAR - a.w) / (b.w - a.w);
        a = mix(a, b, t);
        colorA = mix(colorA, colorB, t);
    } else if (b.w < NEAR) {
        float t = (NEAR - b.w) / (a.w - b.w);
        b = mix(b, a, t);
        colorB = mix(colorB, colorA, t);
    }

    vec2 halfScreen = u_ScreenSize * 0.5;
    vec2 pixelA = a.xy / a.w * halfScreen;
    vec2 pixelB = b.xy / b.w * halfScreen;
    vec2 delta = pixelB - pixelA;
    float len = length(delta);
    vec2 dir = len > 0.0001 ? delta / len : vec2(1.0, 0.0);

    float reach = max(u_Width, 1.0) * 0.5 + 1.0;
    bool atEnd = (gl_VertexIndex & 2) != 0;
    float along = atEnd ? len + reach : -reach;
    float across = (gl_VertexIndex & 1) != 0 ? reach : -reach;

    vec2 pixel = pixelA + dir * along + vec2(-dir.y, dir.x) * across;
    gl_Position = vec4(pixel / halfScreen, 0.5, 1.0);
    v_Color = atEnd ? colorB : colorA;
    v_Pixel = vec2(along, across);
    v_Length = len;
}
