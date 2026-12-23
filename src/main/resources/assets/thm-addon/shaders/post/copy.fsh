#version 330 core
#extension GL_ARB_separate_shader_objects : require
layout(location = 0) in vec2 texCoord;
uniform sampler2D InSampler;
layout(location = 0) out vec4 fragColor;
void main() {
    fragColor = texture(InSampler, texCoord);
}
