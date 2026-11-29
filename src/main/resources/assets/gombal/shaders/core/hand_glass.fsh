#version 330

// BK's hand/glass.fsh: the hand turned into liquid glass - a radial blur through the hand's own pixels, a
// chromatic fringe when enabled, animated reflections and an edge highlight from the depth discontinuity.
//
// One difference from BK: its hideHand relies on the hand writing depth only, so the colour buffer behind it is
// untouched. This client does not suppress the hand's colour, so the frame as it was BEFORE the hand
// (BgTexture) is copied in for exactly that purpose and sampled instead.
uniform sampler2D ColorTexture;
uniform sampler2D DepthTexture;
uniform sampler2D BgTexture;

layout(std140) uniform HandConfig {
    vec4 P0; // x = time, y = effectAlpha, z = intensity (smoke), w = unused
    vec4 P1; // rgb = colour 1
    vec4 P2; // rgb = colour 2
    vec4 P3; // x = width, y = height, z = blurSize, w = quality
    vec4 P4; // x = direction, y = refraction, z = brightness, w = backgroundBlur
    vec4 P5; // x = chromatic, y = distortion, z = hideHand, w = fillGlow
    vec4 P6; // x = glowRadius, y = glowPower, z = glowDispersion, w = unused
};

#define PI 3.14159265

in vec2 texCoord;
out vec4 fragColor;

vec4 liquidGlassBlur(sampler2D tex, vec2 uv, float dir, float qual, float size) {
    vec2 resolution = P3.xy;
    vec2 radius = (size / resolution.y) / resolution;
    vec4 color = texture(tex, uv);
    float total = 1.0;

    for (float d = 0.0; d < PI; d += PI / dir) {
        for (float i = 1.0 / qual; i <= 1.0; i += 1.0 / qual) {
            vec2 offset = vec2(cos(d), sin(d)) * radius * i;
            color += texture(tex, uv + offset);
            total += 1.0;
        }
    }

    return color / total;
}

vec4 matteBlur(sampler2D tex, vec2 uv, float blurRadius) {
    const float TAU = 6.28318530718;
    vec2 resolution = P3.xy;
    vec2 radius = blurRadius / resolution.xy;
    vec4 blur = texture(tex, uv);

    float step = TAU / 16.0;

    for (float d = 0.0; d < TAU; d += step) {
        for (float i = 0.2; i <= 1.0; i += 0.2) {
            blur += texture(tex, uv + vec2(cos(d), sin(d)) * radius * i);
        }
    }

    blur /= 81.0;
    return blur;
}

vec2 glassDistortion(vec2 uv, float time, float strength) {
    float wave1 = sin(uv.y * 10.0 + time * 2.0) * 0.01 * strength;
    float wave2 = cos(uv.x * 8.0 - time * 1.5) * 0.01 * strength;

    vec2 center = vec2(0.5, 0.5);
    vec2 toCenter = uv - center;
    float dist = length(toCenter);
    vec2 radial = toCenter * sin(dist * 15.0 - time * 3.0) * 0.005 * strength;

    return vec2(wave1 + radial.x, wave2 + radial.y);
}

void main() {
    float time = P0.x;
    vec2 resolution = P3.xy;
    float blurSize = P3.z;
    float quality = P3.w;
    float direction = P4.x;
    float refraction = P4.y;
    float brightness = P4.z;
    float backgroundBlur = P4.w;
    bool enableChromatic = P5.x > 0.5;
    bool enableDistortion = P5.y > 0.5;
    bool hideHand = P5.z > 0.5;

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

    vec2 distortedUV = texCoord;
    if (enableDistortion) {
        distortedUV += glassDistortion(texCoord, time, refraction);
    }

    vec4 handColor = texture(ColorTexture, distortedUV);

    vec3 glassColor;
    if (centerDepth < 0.99) {
        if (hideHand) {
            // BK sees the untouched frame here because the hand wrote no colour; ours is the pre-hand copy.
            if (backgroundBlur > 0.1) {
                glassColor = matteBlur(BgTexture, texCoord, backgroundBlur).rgb;
            } else {
                glassColor = texture(BgTexture, texCoord).rgb;
            }
            glassColor *= brightness;
        } else {
            glassColor = liquidGlassBlur(ColorTexture, distortedUV, direction, quality, blurSize).rgb;

            if (enableChromatic) {
                float aberration = 0.003 * refraction;
                float r = liquidGlassBlur(ColorTexture, distortedUV + vec2(aberration, 0.0), direction, quality, blurSize * 0.5).r;
                float b = liquidGlassBlur(ColorTexture, distortedUV - vec2(aberration, 0.0), direction, quality, blurSize * 0.5).b;
                glassColor.r = r;
                glassColor.b = b;
            }

            glassColor *= brightness;
        }
    } else {
        glassColor = handColor.rgb;
    }

    float edgeStrength = 0.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            if (x == 0 && y == 0) continue;
            vec2 offset = vec2(x, y) * texelSize;
            float neighborDepth = texture(DepthTexture, texCoord + offset).r;

            if (neighborDepth > 0.99 && centerDepth < 0.99) {
                float dist = length(vec2(x, y));
                edgeStrength += (1.0 / (dist + 0.1));
            }
        }
    }
    edgeStrength = clamp(edgeStrength * 0.1, 0.0, 1.0);

    vec3 highlight = vec3(1.0) * edgeStrength * 0.3;
    glassColor += highlight;

    float reflection = sin(time * 2.0 + texCoord.x * 20.0) * 0.5 + 0.5;
    reflection *= sin(time * 1.5 + texCoord.y * 15.0) * 0.5 + 0.5;
    glassColor += vec3(reflection * 0.1);

    vec3 finalColor = mix(handColor.rgb, glassColor, 0.7);

    fragColor = vec4(finalColor, mask);
}
