#version 330

// BK's hand/smoke.fsh: the same depth-derived hand mask, filled with the animated smoke pattern its domain
// warping produces. P0.x is the clock, P0.z the intensity, P1.rgb the colour.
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

    vec2 resolution = P3.xy;
    vec2 smokeUv = (2.0 * texCoord - 1.0) * resolution.y / min(resolution.x, resolution.y);

    for (float i = 1.0; i < 10.0; i++) {
        smokeUv.x += 0.6 / i * cos(i * 2.5 * smokeUv.y + P0.x);
        smokeUv.y += 0.6 / i * cos(i * 1.5 * smokeUv.x + P0.x);
    }

    float smokePattern = 0.1 / abs(sin(P0.x - smokeUv.y - smokeUv.x));
    vec3 col = P1.rgb * smokePattern * P0.z;

    fragColor = vec4(mix(originalColor.rgb, col, 0.85), mask);
}
