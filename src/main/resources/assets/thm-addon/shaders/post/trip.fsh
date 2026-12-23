#version 330 core
#extension GL_ARB_separate_shader_objects : require
layout(std140) uniform TripParams {
    vec4 params; // x = time, y = intensity
};
layout(location = 0) in vec2 texCoord;
uniform sampler2D InSampler;
layout(location = 0) out vec4 fragColor;
void main() {
    float t = params.x;
    float k = params.y;
    vec2 uv = texCoord;

    // Nausea-style swirling wave distortion - big, layered waves that swim around.
    float amp = 0.09 * k;
    uv.x += sin(uv.y * 14.0 + t * 2.3) * amp;
    uv.y += cos(uv.x * 11.0 + t * 1.9) * amp;
    uv.x += sin(uv.y * 5.0 - t * 1.1) * amp * 0.7;
    uv.y += cos(uv.x * 6.0 + t * 1.4) * amp * 0.7;
    // Radial pulse dragging everything toward/away from centre (that "walls breathing" feel).
    vec2 c = uv - 0.5;
    float rad = length(c);
    uv += normalize(c + 1e-5) * sin(rad * 18.0 - t * 3.0) * 0.05 * k;
    // Slow whole-screen drift.
    uv += vec2(sin(t * 0.7), cos(t * 0.9)) * 0.03 * k;

    // Chromatic melt: sample R/G/B at drifting offsets so they smear far apart.
    vec2 d = vec2(sin(t * 1.3 + uv.y * 8.0), cos(t * 1.1 + uv.x * 8.0)) * 0.04 * k;
    float r = texture(InSampler, uv + d).r;
    float g = texture(InSampler, uv + d * 0.3).g;
    float b = texture(InSampler, uv - d).b;
    vec3 col = vec3(r, g, b);

    // Saturation boost so the smear reads harder.
    float luma = dot(col, vec3(0.299, 0.587, 0.114));
    col = mix(vec3(luma), col, 1.0 + 1.2 * k);

    // Fast, strong pulsing green <-> red tint.
    float pulse = 0.5 + 0.5 * sin(t * 1.6);
    vec3 tint = mix(vec3(0.2, 1.0, 0.2), vec3(1.0, 0.12, 0.1), pulse);
    col = mix(col, col * tint * 1.4, 0.85 * k);

    // Hard throbbing brightness.
    col *= 1.0 + 0.3 * k * sin(t * 5.0);

    fragColor = vec4(col, 1.0);
}
