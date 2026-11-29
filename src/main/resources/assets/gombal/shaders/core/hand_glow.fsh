#version 330

// BK's hand/glow.fsh: edge detection against the depth buffer, an outward halo sampled around every hand pixel
// and, with fillGlow, a glow-coloured hand with a brighter rim. P6 carries radius / power / dispersion.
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
    float centerDepth = texture(DepthTexture, texCoord).r;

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

    vec3 glowColor = P1.rgb;
    float glowRadius = P6.x;
    float glowPower = P6.y;
    float glowDispersion = P6.z;
    bool fillGlow = P5.w > 0.5;

    float edgeStrength = 0.0;
    float outwardGlow = 0.0;
    int disperseRadius = int(glowDispersion);

    for (int y = -disperseRadius; y <= disperseRadius; y++) {
        for (int x = -disperseRadius; x <= disperseRadius; x++) {
            if (x == 0 && y == 0) continue;

            vec2 offset = vec2(x, y) * texelSize;
            float neighborDepth = texture(DepthTexture, texCoord + offset).r;
            float dist = length(vec2(x, y));

            if (neighborDepth > 0.99 && centerDepth < 0.99) {
                edgeStrength += (1.0 / (dist + 0.1));
            }

            if (centerDepth > 0.99 && neighborDepth < 0.99) {
                float falloff = 1.0 - (dist / float(disperseRadius));
                falloff = pow(falloff, 2.5);
                outwardGlow += falloff * 0.2;
            }
        }
    }

    edgeStrength = clamp(edgeStrength * 0.15, 0.0, 1.0);
    outwardGlow = clamp(outwardGlow, 0.0, 1.0);

    float pulse = 0.9 + sin(P0.x * 2.0) * 0.1;

    if (centerDepth > 0.99 && outwardGlow > 0.01) {
        vec3 dispersedGlow = glowColor * outwardGlow * glowPower * pulse * glowRadius * 10.0;
        fragColor = vec4(dispersedGlow, outwardGlow * 0.8);
        return;
    }

    vec3 finalColor;
    if (fillGlow) {
        vec3 handGlow = glowColor * (glowRadius * 10.0);
        vec3 edgeGlow = glowColor * edgeStrength * glowPower * pulse * 2.5;
        finalColor = mix(originalColor.rgb, handGlow + edgeGlow, 0.75);
    } else {
        vec3 edgeGlow = glowColor * edgeStrength * glowPower * pulse * glowRadius * 25.0;
        finalColor = originalColor.rgb + edgeGlow;
    }

    fragColor = vec4(finalColor, mask);
}
