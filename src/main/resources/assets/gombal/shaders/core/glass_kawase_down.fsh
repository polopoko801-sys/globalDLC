#version 330

// BKClient's kawase_down, unchanged: four diagonal taps half a texel out, averaged. Their uniform set is folded
// into one vec4 - xy = the texel size of the source, z = the pass offset.

uniform sampler2D Scene;

layout(std140) uniform Blur {
    vec4 params;
};

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec2 d = params.xy * (params.z + 0.5);
    vec3 sum = texture(Scene, texCoord + vec2( d.x,  d.y)).rgb;
    sum += texture(Scene, texCoord + vec2(-d.x,  d.y)).rgb;
    sum += texture(Scene, texCoord + vec2( d.x, -d.y)).rgb;
    sum += texture(Scene, texCoord + vec2(-d.x, -d.y)).rgb;
    fragColor = vec4(sum * 0.25, 1.0);
}
