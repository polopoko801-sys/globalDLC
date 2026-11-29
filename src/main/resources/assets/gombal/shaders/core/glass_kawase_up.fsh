#version 330

// BKClient's kawase_up, unchanged: the same four diagonal taps, pushed out by another 1.5x so the up chain
// smooths the coarser level back over the finer one.

uniform sampler2D Scene;

layout(std140) uniform Blur {
    vec4 params;
};

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec2 d = params.xy * (params.z + 0.5) * 1.5;
    vec3 sum = texture(Scene, texCoord + vec2( d.x,  d.y)).rgb;
    sum += texture(Scene, texCoord + vec2(-d.x,  d.y)).rgb;
    sum += texture(Scene, texCoord + vec2( d.x, -d.y)).rgb;
    sum += texture(Scene, texCoord + vec2(-d.x, -d.y)).rgb;
    fragColor = vec4(sum * 0.25, 1.0);
}
