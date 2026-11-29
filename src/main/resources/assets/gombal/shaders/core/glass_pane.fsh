#version 330

// BKClient's liquidglass fragment, line for line: the same SDFs, the same order of operations, the same maths.
//
// What a 1.21.11 GUI pipeline forces to change is only where the numbers come from - BK's per-pane uniforms
// arrive packed in the vertex colour, and their Size/Radius (uniforms there) are recovered from the pane's own
// vertices. Their per-call constants from DrawUtility.drawLiquidGlass are literals here, at the values their
// every call site passes.

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

layout(std140) uniform Globals {
    ivec3 CameraBlockPos;
    vec3 CameraOffset;
    vec2 ScreenSize;
    float GlintAlpha;
    float GameTime;
    int MenuBlurRadius;
    int UseRgss;
};

uniform sampler2D Sampler0; // the frame snapshot

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

// DrawUtility.drawLiquidGlass at every call: Smoothness 0.5, CornerSmoothness (their "squirt") 2, FresnelPower
// 26, FresnelColor white, FresnelAlpha 90/255, BaseAlpha 1, FresnelInvert true, FresnelMix 0.12.
const float Smoothness = 0.5;
const float CornerSmoothness = 2.0;
const float FresnelPower = 26.0;
const vec3 FresnelColor = vec3(1.0);
const float FresnelAlpha = 0.35294118;
const float BaseAlpha = 1.0;
const bool FresnelInvert = true;
const float FresnelMix = 0.12;
// Interface.glassChromatic()'s default. The fourth colour channel carries the glare instead, so this stays fixed.
const float ChromaticStrength = 0.05;

float roundedBoxSDF(vec2 p, vec2 b, vec4 r, float smoothness) {
    r.xy = (p.x > 0.0) ? r.xy : r.zw;
    r.x = (p.y > 0.0) ? r.x : r.y;
    vec2 q = abs(p) - b + r.x;
    vec2 q_clamped = max(q, 0.0);
    float len = pow(pow(q_clamped.x, smoothness) + pow(q_clamped.y, smoothness), 1.0 / smoothness);
    return min(max(q.x, q.y), 0.0) + len - r.x;
}

float sdfUnified(vec2 p, vec2 b, float r, float smoothness) {
    vec2 q = abs(p) - b + r;
    vec2 q_clamped = max(q, 0.0);
    float len = pow(pow(q_clamped.x, smoothness) + pow(q_clamped.y, smoothness), 1.0 / smoothness);
    return min(max(q.x, q.y), 0.0) + len - r;
}

// Sampler0 is the frame after BK's kawase chain (GlassBlur runs it once per frame, before the HUD). Like their
// fragment, the pane takes a single tap per channel - the blur is already in the texture.

void main() {
    // Their Size/Radius uniforms, rebuilt from the pane's own vertices: the local coordinate runs 0..1 across
    // the quad, so its derivative is one over the pane's size in frame pixels.
    vec2 Size = vec2(1.0 / max(abs(dFdx(texCoord0.x)), 1.0e-6), 1.0 / max(abs(dFdy(texCoord0.y)), 1.0e-6));
    vec2 center = Size * 0.5;
    vec2 box_half_size = center - 1.0;
    vec2 pos = (texCoord0 - 0.5) * Size;

    // vertexColor: r = radius / short side, g = GlobalAlpha, b = DistortStrength, a = GlareStrength
    vec4 Radius = vec4(clamp(vertexColor.r, 0.0, 0.5) * min(Size.x, Size.y));
    float GlobalAlpha = vertexColor.g;
    float DistortStrength = vertexColor.b;
    float GlareStrength = vertexColor.a;
    vec4 FragColor = vec4(1.0);

    float distance = roundedBoxSDF(-pos, box_half_size, Radius, CornerSmoothness);
    float alpha = 1.0 - smoothstep(1.0 - Smoothness, 1.0, distance);

    float rMax = max(max(Radius.x, Radius.y), max(Radius.z, Radius.w));
    float eps = 2.0;
    float sdfC = sdfUnified(pos, box_half_size, rMax, CornerSmoothness);
    float sdfRx = sdfUnified(pos + vec2(eps, 0.0), box_half_size, rMax, CornerSmoothness);
    float sdfRy = sdfUnified(pos + vec2(0.0, eps), box_half_size, rMax, CornerSmoothness);
    vec2 grad = vec2(sdfRx - sdfC, sdfRy - sdfC);
    float gradLen = length(grad);
    vec2 edgeNormal = gradLen > 0.001 ? grad / gradLen : vec2(0.0);

    float sdfVal = sdfUnified(pos, box_half_size, rMax, CornerSmoothness);

    float nmerged = -sdfVal;
    float refThickness = clamp(min(box_half_size.x, box_half_size.y) * 0.35, 2.0, 15.0);
    float xR = clamp(1.0 - nmerged / max(refThickness, 1.0), 0.0, 1.0);
    float thetaI = asin(xR * xR);
    float ior = 1.0 + DistortStrength * 4.0;
    float sinThetaT = clamp(sin(thetaI) / max(ior, 1.001), -1.0, 1.0);
    float thetaT = asin(sinThetaT);
    float edgeFactor = -tan(thetaT - thetaI);
    float refFade = 1.0 - smoothstep(refThickness * 0.25, refThickness, nmerged);
    edgeFactor *= refFade;

    vec2 refrPx = -edgeNormal * edgeFactor * DistortStrength * 90.0;
    vec2 refrOffset = vec2(refrPx.x / ScreenSize.x, -refrPx.y / ScreenSize.y);

    // Their TexCoord is the pane's place on screen, written per vertex; here it comes from the fragment itself.
    // The snapshot is the framebuffer, so dividing by its own size is the same mapping.
    vec2 TexCoord = gl_FragCoord.xy / vec2(textureSize(Sampler0, 0));

    vec2 baseTexCoord = clamp(TexCoord + refrOffset, 0.0, 1.0);

    vec4 texColor;
    if (ChromaticStrength > 0.001) {
        vec2 chromOffset = refrOffset * ChromaticStrength;
        vec4 texR = texture(Sampler0, clamp(baseTexCoord + chromOffset, 0.0, 1.0));
        vec4 texG = texture(Sampler0, baseTexCoord);
        vec4 texB = texture(Sampler0, clamp(baseTexCoord - chromOffset, 0.0, 1.0));
        texColor = vec4(texR.r, texG.g, texB.b, texG.a) * FragColor;
    } else {
        texColor = texture(Sampler0, baseTexCoord) * FragColor;
    }

    float seamBlend = smoothstep(refThickness * 0.5, refThickness, nmerged);
    if (seamBlend > 0.001) {
        vec3 seamOrigin = texture(Sampler0, clamp(TexCoord, 0.0, 1.0)).rgb * FragColor.rgb;
        texColor.rgb = mix(texColor.rgb, seamOrigin, seamBlend);
    }

    float fresnelRange = clamp(min(box_half_size.x, box_half_size.y) * 0.5, 2.0, 30.0);
    float edge_gradient = 1.0 - smoothstep(0.0, fresnelRange, -sdfVal);

    float fresnel;
    float base = FresnelInvert ? edge_gradient : (1.0 - edge_gradient);

    if (FresnelPower > 20.0) {
        fresnel = exp(FresnelPower * log(clamp(base, 0.001, 1.0)));
    } else {
        fresnel = pow(base, FresnelPower);
    }
    fresnel = clamp(fresnel, 0.0, 1.0);

    vec3 finalColor = mix(texColor.rgb, FresnelColor, fresnel * FresnelMix);
    float finalAlpha = mix(BaseAlpha, FresnelAlpha, fresnel) * alpha;

    if (finalAlpha < 0.001) {
        discard;
    }

    if (GlareStrength > 0.001) {
        float edgeDist = abs(roundedBoxSDF(-pos, box_half_size, Radius, CornerSmoothness));
        float edgeGlow = exp(-edgeDist * edgeDist * 10.0);
        float angle = atan(pos.y, pos.x);
        if (angle < 0.0) angle += 6.2831853;
        float diff1 = abs(angle - 0.785398);
        float diff2 = abs(angle - 3.92699);
        float angleDiff = min(diff1, diff2);
        angleDiff = min(angleDiff, 6.2831853 - angleDiff);
        float angleGlow = exp(-angleDiff * angleDiff * 1.5);
        float waterGlare = edgeGlow * angleGlow * GlareStrength * alpha;
        finalColor += vec3(waterGlare);
        finalAlpha = max(finalAlpha, waterGlare * 0.5);
    }

    fragColor = vec4(finalColor, finalAlpha * GlobalAlpha);
}
