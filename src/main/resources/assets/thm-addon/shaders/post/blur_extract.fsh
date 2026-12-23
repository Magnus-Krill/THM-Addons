#version 330 core
#extension GL_ARB_separate_shader_objects : require
// Samples in gl_FragCoord space (bottom-left origin) to match the scissor and blit coordinates.
layout(std140) uniform BlitRect {
    vec4 rectPixels;
    vec4 fbSize;
};
layout(location = 0) in vec2 texCoord;
uniform sampler2D InSampler;
layout(location = 0) out vec4 fragColor;
void main() {
    vec2 srcPixels = rectPixels.xy + texCoord * rectPixels.zw;
    fragColor = texture(InSampler, srcPixels / fbSize.xy);
}
