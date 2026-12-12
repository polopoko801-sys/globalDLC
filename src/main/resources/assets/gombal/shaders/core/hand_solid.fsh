#version 330

// BK's hand/solid.fsh, computing exactly what it computed: the first-person hand is found by depth (anything
// nearer than the sky), filled with the vertical two-colour gradient that breathes with `time`, and mixed over
// the frame by effectAlpha. Only the plumbing changed - our pipelines give the fragment stage a `texCoord`
// varying and a std140 block instead of loose uniforms.
uniform sampler2D ColorTexture;
uniform sampler2D DepthTexture;

layout(std140) uniform HandConfig {
    vec4 P0; // x = time, y = effectAlpha, z = intensity (smoke), w = unused
    vec4 P1; // rgb = colour 1
    vec4 P2; // rgb = colour 2
    vec4 P3; // x = width, y = height, z = blurSize, w = quality
    vec4 P4; // x = direction, y = refraction, z = brightness, w = backgroundBlur
    vec4 P5; // x = chromatic, y = distortion, z = hideHand, w = fillGlow
    vec4 P6; // x = glowRadius, y = glowPower, z = glowDispersion, w = unused
};

in vec2 texCoord;
out vec4 fragColor;

vec3 createVerticalGradient(vec2 coord, vec3 color1, vec3 color2, float t) {
    float factor = coord.y + t;
    factor = sin(factor * 3.14159 * 2.0) * 0.5 + 0.5;
    return mix(color1, color2, factor);
}

void main() {
    vec4 originalColor = texture(ColorTexture, texCoord);
    vec2 texelSize = 1.0 / textureSize(DepthTexture, 0);

    float minDepth = 1.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 offset = vec2(x, y) * texelSize;
            minDepth = min(minDepth, texture(DepthTexture, texCoord + offset).r);
        }
    }

    float mask = smoothstep(0.99, 0.98, minDepth);
    if (mask < 0.01) {
        discard;
    }

    vec3 gradientColor = createVerticalGradient(texCoord, P1.rgb, P2.rgb, P0.x);
    float brightness = 0.85 + sin(P0.x * 6.28318) * 0.15;
    gradientColor *= brightness;

    fragColor = vec4(mix(originalColor.rgb, gradientColor, P0.y), mask);
}
