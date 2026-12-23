#version 330 core
layout(std140) uniform BlitRect {
    vec4 rectPixels;
    vec4 fbSize;
};
uniform sampler2D InSampler;
layout(location = 0) out vec4 fragColor;
void main() {
    vec2 localUV = (gl_FragCoord.xy - rectPixels.xy) / rectPixels.zw;
    // fbSize.z is the corner radius in pixels.
    vec2 p = gl_FragCoord.xy - rectPixels.xy - rectPixels.zw * 0.5;
    float radius = min(fbSize.z, min(rectPixels.z, rectPixels.w) * 0.5);
    vec2 q = abs(p) - rectPixels.zw * 0.5 + radius;
    float distance = length(max(q, vec2(0.0))) + min(max(q.x, q.y), 0.0) - radius;
    fragColor = vec4(texture(InSampler, localUV).rgb, clamp(0.5 - distance, 0.0, 1.0));
}
