#version 330 core
#extension GL_ARB_separate_shader_objects : require
layout(std140) uniform BlurParams {
    vec4 params;
};
layout(location = 0) in vec2 texCoord;
uniform sampler2D InSampler;
layout(location = 0) out vec4 fragColor;
void main() {
    vec4 sum = texture(InSampler, texCoord);
    float total = 1.0;
    float radius = params.z;
    for (float i = 1.0; i <= radius; i += 1.0) {
        sum += texture(InSampler, texCoord + params.xy * i);
        sum += texture(InSampler, texCoord - params.xy * i);
        total += 2.0;
    }
    fragColor = sum / total;
}
